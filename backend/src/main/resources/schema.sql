CREATE TABLE IF NOT EXISTS app_user (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, username VARCHAR(64) NOT NULL UNIQUE, display_name VARCHAR(80) NOT NULL,
 password_hash VARCHAR(100) NOT NULL, role VARCHAR(20) NOT NULL, active BOOLEAN NOT NULL DEFAULT TRUE, token_version INT NOT NULL DEFAULT 0
);
CREATE TABLE IF NOT EXISTS course (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, name VARCHAR(120) NOT NULL UNIQUE, description VARCHAR(500) NOT NULL DEFAULT '', active BOOLEAN NOT NULL DEFAULT TRUE
);
CREATE TABLE IF NOT EXISTS teaching_class (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, course_id BIGINT NOT NULL, name VARCHAR(120) NOT NULL UNIQUE, teacher_id BIGINT, active BOOLEAN NOT NULL DEFAULT TRUE,
 KEY idx_class_teacher (teacher_id), KEY idx_class_course (course_id),
 FOREIGN KEY(course_id) REFERENCES course(id), FOREIGN KEY(teacher_id) REFERENCES app_user(id)
);
CREATE TABLE IF NOT EXISTS class_student (
 class_id BIGINT NOT NULL, student_id BIGINT NOT NULL, PRIMARY KEY(class_id,student_id), KEY idx_class_student_student (student_id),
 FOREIGN KEY(class_id) REFERENCES teaching_class(id), FOREIGN KEY(student_id) REFERENCES app_user(id)
);
CREATE TABLE IF NOT EXISTS knowledge (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, name VARCHAR(100) NOT NULL UNIQUE, description VARCHAR(1000) NOT NULL
);
CREATE TABLE IF NOT EXISTS knowledge_edge (
 from_id BIGINT NOT NULL, to_id BIGINT NOT NULL, PRIMARY KEY(from_id,to_id), FOREIGN KEY(from_id) REFERENCES knowledge(id), FOREIGN KEY(to_id) REFERENCES knowledge(id)
);
CREATE TABLE IF NOT EXISTS question (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, knowledge_id BIGINT NOT NULL, type VARCHAR(20) NOT NULL, difficulty INT NOT NULL,
 stem VARCHAR(3000) NOT NULL, options_json TEXT NOT NULL, answer TEXT NOT NULL, rubric TEXT NOT NULL,
 active BOOLEAN NOT NULL DEFAULT TRUE, course_id BIGINT, owner_id BIGINT,
 KEY idx_question_course (course_id), KEY idx_question_owner (owner_id),
 FOREIGN KEY(knowledge_id) REFERENCES knowledge(id), FOREIGN KEY(course_id) REFERENCES course(id), FOREIGN KEY(owner_id) REFERENCES app_user(id)
);
CREATE TABLE IF NOT EXISTS paper (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, title VARCHAR(150) NOT NULL, creator_id BIGINT NOT NULL, course_id BIGINT,
 KEY idx_paper_creator (creator_id), KEY idx_paper_course (course_id),
 FOREIGN KEY(creator_id) REFERENCES app_user(id), FOREIGN KEY(course_id) REFERENCES course(id)
);
CREATE TABLE IF NOT EXISTS paper_question (
 paper_id BIGINT NOT NULL, question_id BIGINT NOT NULL, position INT NOT NULL, points INT NOT NULL,
 snapshot_json TEXT NOT NULL, PRIMARY KEY(paper_id,question_id), UNIQUE(paper_id,position), FOREIGN KEY(paper_id) REFERENCES paper(id), FOREIGN KEY(question_id) REFERENCES question(id)
);
CREATE TABLE IF NOT EXISTS exam (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, paper_id BIGINT NOT NULL, title VARCHAR(150) NOT NULL, creator_id BIGINT NOT NULL,
 start_ms BIGINT NOT NULL, end_ms BIGINT NOT NULL, duration_min INT NOT NULL, parent_id BIGINT,
 released BOOLEAN NOT NULL DEFAULT FALSE, course_id BIGINT, class_id BIGINT,
 KEY idx_exam_creator (creator_id), KEY idx_exam_course (course_id),
 FOREIGN KEY(paper_id) REFERENCES paper(id), FOREIGN KEY(parent_id) REFERENCES exam(id), FOREIGN KEY(creator_id) REFERENCES app_user(id),
 FOREIGN KEY(course_id) REFERENCES course(id), FOREIGN KEY(class_id) REFERENCES teaching_class(id)
);
CREATE TABLE IF NOT EXISTS exam_invitee (
 exam_id BIGINT NOT NULL, user_id BIGINT NOT NULL, PRIMARY KEY(exam_id,user_id), FOREIGN KEY(exam_id) REFERENCES exam(id), FOREIGN KEY(user_id) REFERENCES app_user(id)
);
CREATE TABLE IF NOT EXISTS attempt (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, exam_id BIGINT NOT NULL, student_id BIGINT NOT NULL, started_ms BIGINT NOT NULL, deadline_ms BIGINT NOT NULL,
 submitted_ms BIGINT, state VARCHAR(20) NOT NULL, score INT NOT NULL DEFAULT 0, UNIQUE(exam_id,student_id),
 KEY idx_attempt_state_deadline (state, deadline_ms), KEY idx_attempt_student (student_id, state),
 FOREIGN KEY(exam_id) REFERENCES exam(id), FOREIGN KEY(student_id) REFERENCES app_user(id)
);
CREATE TABLE IF NOT EXISTS response (
 attempt_id BIGINT NOT NULL, question_id BIGINT NOT NULL, response_text TEXT NOT NULL, score INT, ai_score INT, ai_reason TEXT, review_reason TEXT,
 PRIMARY KEY(attempt_id,question_id), FOREIGN KEY(attempt_id) REFERENCES attempt(id), FOREIGN KEY(question_id) REFERENCES question(id)
);
CREATE TABLE IF NOT EXISTS audit_log (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, actor_id BIGINT, actor_role VARCHAR(20), action VARCHAR(64) NOT NULL, detail VARCHAR(300) NOT NULL, created_ms BIGINT NOT NULL,
 KEY idx_audit_action (action), KEY idx_audit_actor (actor_id, created_ms), KEY idx_audit_created (created_ms)
);
CREATE TABLE IF NOT EXISTS system_config (
 config_key VARCHAR(64) PRIMARY KEY, config_value VARCHAR(1000) NOT NULL, updated_ms BIGINT NOT NULL, updated_by BIGINT
);
