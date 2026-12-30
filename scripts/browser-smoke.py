"""Optional Chromium end-to-end check against the MySQL smoke database.

Requires `pip install playwright` and `playwright install chromium`;
set SMOKE_DB_PASSWORD (or DB_PASSWORD) and prepare scripts/mysql-smoke-db.sql first.
"""
import os, pathlib, json, tempfile, importlib.util
from playwright.sync_api import sync_playwright

spec = importlib.util.spec_from_file_location("http_smoke", pathlib.Path(__file__).with_name("http-smoke.py"))
http = importlib.util.module_from_spec(spec)
spec.loader.exec_module(http)

BASE = http.BASE
out = pathlib.Path(os.environ.get("SCREENSHOTS", "browser-smoke-output")).resolve()
out.mkdir(parents=True, exist_ok=True)

with tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as tmp:
    env = http.smoke_env()
    with open(out / "server.log", "w") as log:
        p = http.launch(env, tmp, log)
        try:
            http.wait_ready()
            admin = http.login("admin", http.ADMIN_PASSWORD)
            fx = http.seed_fixture(admin)
            with sync_playwright() as pw:
                kwargs = {"headless": True, "args": ["--no-sandbox", "--disable-dev-shm-usage"]}
                if os.environ.get("CHROME"):
                    kwargs["executable_path"] = os.environ["CHROME"]
                browser = pw.chromium.launch(**kwargs)
                page = browser.new_page(viewport={"width": 1440, "height": 900})
                errors = []
                page.on("pageerror", lambda e: errors.append(str(e)))
                page.goto(BASE)
                page.get_by_placeholder("请输入用户名").wait_for()
                page.screenshot(path=str(out / "01-login.png"))

                def ui_login(name, password):
                    page.get_by_placeholder("请输入用户名").fill(name)
                    page.get_by_placeholder("请输入密码").fill(password)
                    page.get_by_role("button", name="登录系统").click()
                    page.get_by_role("heading", name="你好，", exact=False).wait_for(timeout=12000)

                def logout():
                    page.get_by_title("退出登录").click()
                    page.get_by_placeholder("请输入用户名").wait_for()

                # 管理员端：平台总览 / 课程班级 / 用户权限 / 系统配置
                ui_login("admin", http.ADMIN_PASSWORD)
                for label in ("平台总览", "课程班级", "用户权限", "系统配置"):
                    assert page.get_by_role("link", name=label).is_visible(), label
                page.screenshot(path=str(out / "02-admin-dashboard.png"))
                logout()

                # 教师端：教学工作台 / 题库管理 / 我的操作，且无用户权限入口
                ui_login(fx["teacher_user"], fx["teacher_pass"])
                for label in ("教学工作台", "题库管理", "我的操作"):
                    assert page.get_by_role("link", name=label).is_visible(), label
                assert page.get_by_role("link", name="用户权限").count() == 0
                page.get_by_role("link", name="题库管理").click()
                page.get_by_text(fx["question_stem"], exact=True).wait_for()
                page.screenshot(path=str(out / "03-teacher-bank.png"))
                logout()

                # 学生端：学习首页 / 我的考试，且无管理入口
                ui_login(fx["student_user"], fx["student_pass"])
                for label in ("学习首页", "我的考试", "成绩与学情"):
                    assert page.get_by_role("link", name=label).is_visible(), label
                assert page.get_by_role("link", name="用户权限").count() == 0
                page.get_by_role("link", name="我的考试").click()
                page.get_by_text(fx["question_stem"], exact=True).wait_for()
                assert page.evaluate("document.documentElement.scrollWidth <= window.innerWidth+1")
                page.screenshot(path=str(out / "04-student-exams.png"))
                assert not errors, errors
                browser.close()
                print(json.dumps({"result": "PASS", "pageErrors": errors, "teacherBankVisible": True}, ensure_ascii=False))
        finally:
            http.stop(p)
