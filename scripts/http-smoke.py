"""Run the packaged UI/API against a dedicated MySQL smoke database and exercise a full exam over real HTTP.

Python 3 only. Prerequisites:
  1. mysql -u root -p < scripts/mysql-smoke-db.sql     (creates database exam_smoke)
  2. Set SMOKE_DB_PASSWORD (or DB_PASSWORD) to the MySQL password of exam_app.
     Optional: SMOKE_DB_URL, SMOKE_DB_USER, SMOKE_PORT.
Every run creates uniquely named users/course/class/question/paper/exam so the smoke database can be reused.
"""
import json, os, pathlib, subprocess, tempfile, time, urllib.request, urllib.error, uuid

ROOT = pathlib.Path(__file__).resolve().parents[1]
JAR = ROOT / "backend" / "target" / "test-system-1.0.0.jar"
PORT = int(os.environ.get("SMOKE_PORT", "18087"))
BASE = f"http://127.0.0.1:{PORT}"
OPENER = urllib.request.build_opener(urllib.request.ProxyHandler({}))
ADMIN_PASSWORD = "SmokeAdmin123!"
JWT_SECRET = "smoke-test-jwt-secret-at-least-32-characters"


def req(path, body=None, token=None, method=None):
    headers = {"Content-Type": "application/json"}
    if token:
        headers["Authorization"] = "Bearer " + token
    data = json.dumps(body, ensure_ascii=False).encode() if body is not None else None
    r = urllib.request.Request(BASE + path, data=data, headers=headers, method=method)
    try:
        with OPENER.open(r, timeout=15) as f:
            if path == "/":
                return f.read().decode()
            return json.load(f)
    except urllib.error.HTTPError as e:
        detail = e.read().decode("utf-8", "replace")
        raise AssertionError(f"{method or ('POST' if body is not None else 'GET')} {path} -> HTTP {e.code}: {detail}") from None


def login(user, password):
    return req("/api/login", {"username": user, "password": password})["token"]


def smoke_env():
    password = os.environ.get("SMOKE_DB_PASSWORD") or os.environ.get("DB_PASSWORD")
    if not password:
        raise SystemExit(
            "缺少 MySQL 密码：请先以 root 执行 scripts/mysql-smoke-db.sql 创建 exam_smoke 测试库，"
            "再设置环境变量 SMOKE_DB_PASSWORD（PowerShell：$env:SMOKE_DB_PASSWORD='...'）。"
        )
    env = dict(os.environ)
    env.update(
        PORT=str(PORT),
        DB_URL=os.environ.get("SMOKE_DB_URL", "jdbc:mysql://127.0.0.1:3306/exam_smoke?characterEncoding=UTF-8&serverTimezone=UTC"),
        DB_USER=os.environ.get("SMOKE_DB_USER", "exam_app"),
        DB_PASSWORD=password,
        ADMIN_PASSWORD=ADMIN_PASSWORD,
        JWT_SECRET=JWT_SECRET,
        AI_BASE_URL="",
        AI_API_KEY="",
        AI_MODEL="",
    )
    return env


def launch(env, cwd, log):
    return subprocess.Popen(
        ["java", "-jar", str(JAR), "--server.address=127.0.0.1"],
        cwd=cwd, env=env, stdout=log, stderr=subprocess.STDOUT,
    )


def stop(p):
    # Windows 上直接 terminate 有时只结束启动器，用 taskkill /T 连同子进程一起清理。
    if p.poll() is None and os.name == "nt":
        subprocess.run(["taskkill", "/F", "/T", "/PID", str(p.pid)], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    elif p.poll() is None:
        p.terminate()
    try:
        p.wait(timeout=10)
    except subprocess.TimeoutExpired:
        p.kill()
        p.wait()


def wait_ready(attempts=160):
    for _ in range(attempts):
        try:
            if req("/api/health")["status"] == "ok":
                return
        except (OSError, AssertionError):
            time.sleep(0.25)
    raise RuntimeError("App did not start (check the server log)")


def seed_fixture(admin):
    """通过真实 API 创建一次冒烟所需的教师、学生、课程、班级、知识点、题目、试卷与考试。"""
    tag = uuid.uuid4().hex[:6]
    teacher_user, teacher_pass = f"smoke_t_{tag}", "SmokeTeacher123!"
    student_user, student_pass = f"smoke_s_{tag}", "SmokeStudent123!"
    teacher_id = req("/api/users", {"username": teacher_user, "displayName": "冒烟教师", "role": "TEACHER", "password": teacher_pass}, admin)["id"]
    student_id = req("/api/users", {"username": student_user, "displayName": "冒烟学生", "role": "STUDENT", "password": student_pass}, admin)["id"]
    course_id = req("/api/courses", {"name": f"冒烟课程{tag}", "description": "HTTP 冒烟专用课程"}, admin)["id"]
    class_id = req("/api/classes", {"courseId": course_id, "name": f"冒烟班级{tag}", "teacherId": teacher_id}, admin)["id"]
    req(f"/api/classes/{class_id}/students", {"studentIds": [student_id]}, admin)
    teacher = login(teacher_user, teacher_pass)
    knowledge_id = req("/api/knowledge", {"name": f"冒烟知识点{tag}", "description": "HTTP 冒烟专用知识点"}, teacher)["id"]
    stem = f"HTTP 冒烟测试题 {tag}"
    question_id = req("/api/questions", {
        "knowledgeId": knowledge_id, "type": "SINGLE", "difficulty": 1, "stem": stem,
        "options": ["正确选项", "错误选项"], "answer": "A", "rubric": "", "courseId": course_id,
    }, teacher)["id"]
    paper_id = req("/api/papers", {
        "title": f"HTTP 冒烟试卷 {tag}", "courseId": course_id,
        "questions": [{"id": question_id, "points": 10}],
    }, teacher)["id"]
    now = int(time.time() * 1000)
    exam_id = req("/api/exams", {
        "title": f"HTTP 冒烟考试 {tag}", "paperId": paper_id, "courseId": course_id, "classId": class_id,
        "startMs": now - 1000, "endMs": now + 120000, "durationMin": 1,
    }, teacher)["id"]
    return {
        "tag": tag, "teacher_user": teacher_user, "teacher_pass": teacher_pass,
        "student_user": student_user, "student_pass": student_pass,
        "teacher_id": teacher_id, "student_id": student_id, "course_id": course_id, "class_id": class_id,
        "knowledge_id": knowledge_id, "question_id": question_id, "question_stem": stem,
        "paper_id": paper_id, "exam_id": exam_id,
    }


def main():
    with tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as tmp:
        env = smoke_env()
        log_path = pathlib.Path(tmp) / "app.log"
        with open(log_path, "w+") as log:
            p = launch(env, tmp, log)
            try:
                wait_ready()
                assert "知衡" in req("/")
                admin = login("admin", ADMIN_PASSWORD)
                fx = seed_fixture(admin)
                student = login(fx["student_user"], fx["student_pass"])
                teacher = login(fx["teacher_user"], fx["teacher_pass"])
                attempt = req(f"/api/exams/{fx['exam_id']}/start", {}, student)["id"]
                detail = req(f"/api/attempts/{attempt}", token=student)
                assert "answer" not in detail["questions"][0]
                assert req(f"/api/attempts/{attempt}/answers", {"answers": {str(fx["question_id"]): "A"}}, student, "PUT")["saved"]
                assert req(f"/api/attempts/{attempt}/submit", {"answers": {}}, student)["state"] == "GRADED"
                rows = req(f"/api/exams/{fx['exam_id']}/attempts", token=teacher)
                assert rows[0]["score"] == 10
                print("PASS: MySQL 冒烟（打包页面、登录、课程/班级、题库、组卷、发布考试、开考、安全答卷、保存、交卷、自动评分）")
            except Exception:
                log.flush()
                tail = log_path.read_text(encoding="utf-8", errors="replace")[-2500:]
                print("---- app.log (tail) ----\n" + tail)
                raise
            finally:
                stop(p)


if __name__ == "__main__":
    main()
