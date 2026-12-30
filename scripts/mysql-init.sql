-- 知衡 · 高校智能考试管理系统 —— MySQL 8.x 手动初始化脚本
-- 用途：在 Navicat / 宝塔数据库面板 / mysql 命令行中手动建表。
-- 正常情况下应用启动时会自动执行 backend/src/main/resources/schema.sql（CREATE TABLE IF NOT EXISTS，可重复执行），
-- 本脚本用于需要提前建表、或希望表注释/显式 utf8mb4 的部署方式。两处 DDL 必须保持一致。
--
-- 建库示例（按需取消注释并修改库名/账号/密码）：
-- CREATE DATABASE IF NOT EXISTS exam CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
-- CREATE USER 'exam_app'@'127.0.0.1' IDENTIFIED BY '替换为强密码';
-- GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, INDEX, REFERENCES ON exam.* TO 'exam_app'@'127.0.0.1';
-- FLUSH PRIVILEGES;
-- USE exam;

SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS app_user (
  id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '用户 ID',
  username VARCHAR(64) NOT NULL COMMENT '登录名，唯一',
  display_name VARCHAR(80) NOT NULL COMMENT '显示姓名',
  password_hash VARCHAR(100) NOT NULL COMMENT 'BCrypt 哈希',
  role VARCHAR(20) NOT NULL COMMENT 'ADMIN / TEACHER / STUDENT',
  active BOOLEAN NOT NULL DEFAULT TRUE COMMENT '是否启用',
  token_version INT NOT NULL DEFAULT 0 COMMENT '令牌版本，改密、停用、重置密码时递增使旧 JWT 失效',
  UNIQUE KEY uk_user_username (username)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户';

CREATE TABLE IF NOT EXISTS course (
  id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '课程 ID',
  name VARCHAR(120) NOT NULL COMMENT '课程名称，唯一',
  description VARCHAR(500) NOT NULL DEFAULT '' COMMENT '课程描述',
  active BOOLEAN NOT NULL DEFAULT TRUE COMMENT '是否启用',
  UNIQUE KEY uk_course_name (name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='课程（教学数据隔离的顶层单位）';

CREATE TABLE IF NOT EXISTS teaching_class (
  id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '教学班 ID',
  course_id BIGINT NOT NULL COMMENT '所属课程',
  name VARCHAR(120) NOT NULL COMMENT '教学班名称，全局唯一（批量导入学生按名称匹配）',
  teacher_id BIGINT NULL COMMENT '授课教师 ID',
  active BOOLEAN NOT NULL DEFAULT TRUE COMMENT '是否启用',
  UNIQUE KEY uk_class_name (name),
  KEY idx_class_teacher (teacher_id),
  KEY idx_class_course (course_id),
  CONSTRAINT fk_class_course FOREIGN KEY (course_id) REFERENCES course(id),
  CONSTRAINT fk_class_teacher FOREIGN KEY (teacher_id) REFERENCES app_user(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='教学班（授课教师负责范围）';

CREATE TABLE IF NOT EXISTS class_student (
  class_id BIGINT NOT NULL COMMENT '教学班 ID',
  student_id BIGINT NOT NULL COMMENT '学生 ID',
  PRIMARY KEY (class_id, student_id),
  KEY idx_class_student_student (student_id),
  CONSTRAINT fk_cs_class FOREIGN KEY (class_id) REFERENCES teaching_class(id),
  CONSTRAINT fk_cs_student FOREIGN KEY (student_id) REFERENCES app_user(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='教学班学生名单';

CREATE TABLE IF NOT EXISTS knowledge (
  id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '知识点 ID',
  name VARCHAR(100) NOT NULL COMMENT '知识点名称，唯一',
  description VARCHAR(1000) NOT NULL COMMENT '知识点描述',
  UNIQUE KEY uk_knowledge_name (name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='知识点';

CREATE TABLE IF NOT EXISTS knowledge_edge (
  from_id BIGINT NOT NULL COMMENT '前置/子知识点 ID',
  to_id BIGINT NOT NULL COMMENT '关联知识点 ID',
  PRIMARY KEY (from_id, to_id),
  CONSTRAINT fk_edge_from FOREIGN KEY (from_id) REFERENCES knowledge(id),
  CONSTRAINT fk_edge_to FOREIGN KEY (to_id) REFERENCES knowledge(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='知识点图谱邻接表';

CREATE TABLE IF NOT EXISTS question (
  id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '题目 ID',
  knowledge_id BIGINT NOT NULL COMMENT '所属知识点',
  type VARCHAR(20) NOT NULL COMMENT 'SINGLE / MULTIPLE / TRUE_FALSE / SUBJECTIVE',
  difficulty INT NOT NULL COMMENT '难度 1-3',
  stem VARCHAR(3000) NOT NULL COMMENT '题干',
  options_json TEXT NOT NULL COMMENT '选项 JSON 数组',
  answer TEXT NOT NULL COMMENT '参考答案（客观题为选项字母，主观题为要点）',
  rubric TEXT NOT NULL COMMENT '评分标准',
  active BOOLEAN NOT NULL DEFAULT TRUE COMMENT '是否有效，归档为 FALSE',
  course_id BIGINT NULL COMMENT '所属课程；NULL 表示共享题库（所有教师可读可用）',
  owner_id BIGINT NULL COMMENT '创建者/归属教师 ID，决定题目由谁维护',
  KEY idx_question_course (course_id),
  KEY idx_question_owner (owner_id),
  CONSTRAINT fk_question_knowledge FOREIGN KEY (knowledge_id) REFERENCES knowledge(id),
  CONSTRAINT fk_question_course FOREIGN KEY (course_id) REFERENCES course(id),
  CONSTRAINT fk_question_owner FOREIGN KEY (owner_id) REFERENCES app_user(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='题库';

CREATE TABLE IF NOT EXISTS paper (
  id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '试卷 ID',
  title VARCHAR(150) NOT NULL COMMENT '试卷标题',
  creator_id BIGINT NOT NULL COMMENT '创建教师',
  course_id BIGINT NULL COMMENT '归属课程；NULL 表示通用试卷',
  KEY idx_paper_creator (creator_id),
  KEY idx_paper_course (course_id),
  CONSTRAINT fk_paper_creator FOREIGN KEY (creator_id) REFERENCES app_user(id),
  CONSTRAINT fk_paper_course FOREIGN KEY (course_id) REFERENCES course(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='试卷';

CREATE TABLE IF NOT EXISTS paper_question (
  paper_id BIGINT NOT NULL COMMENT '试卷 ID',
  question_id BIGINT NOT NULL COMMENT '题目 ID',
  position INT NOT NULL COMMENT '题序',
  points INT NOT NULL COMMENT '分值',
  snapshot_json TEXT NOT NULL COMMENT '组卷时的题目快照，隔离后续题库修改',
  PRIMARY KEY (paper_id, question_id),
  UNIQUE KEY uk_pq_position (paper_id, position),
  CONSTRAINT fk_pq_paper FOREIGN KEY (paper_id) REFERENCES paper(id),
  CONSTRAINT fk_pq_question FOREIGN KEY (question_id) REFERENCES question(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='试卷题目及快照';

CREATE TABLE IF NOT EXISTS exam (
  id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '考试 ID',
  paper_id BIGINT NOT NULL COMMENT '所用试卷',
  title VARCHAR(150) NOT NULL COMMENT '考试标题',
  creator_id BIGINT NOT NULL COMMENT '创建教师',
  start_ms BIGINT NOT NULL COMMENT '开始时间（UTC 毫秒时间戳）',
  end_ms BIGINT NOT NULL COMMENT '结束时间（UTC 毫秒时间戳）',
  duration_min INT NOT NULL COMMENT '答题时长（分钟）',
  parent_id BIGINT NULL COMMENT '补考来源考试 ID，普通考试为 NULL',
  released BOOLEAN NOT NULL DEFAULT FALSE COMMENT '成绩是否已发布',
  course_id BIGINT NULL COMMENT '所属课程；NULL 表示通用考试（不限课程）',
  class_id BIGINT NULL COMMENT '限定教学班；NULL 表示不限班级',
  KEY idx_exam_creator (creator_id),
  KEY idx_exam_course (course_id),
  CONSTRAINT fk_exam_paper FOREIGN KEY (paper_id) REFERENCES paper(id),
  CONSTRAINT fk_exam_parent FOREIGN KEY (parent_id) REFERENCES exam(id),
  CONSTRAINT fk_exam_creator FOREIGN KEY (creator_id) REFERENCES app_user(id),
  CONSTRAINT fk_exam_course FOREIGN KEY (course_id) REFERENCES course(id),
  CONSTRAINT fk_exam_class FOREIGN KEY (class_id) REFERENCES teaching_class(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='考试';

CREATE TABLE IF NOT EXISTS exam_invitee (
  exam_id BIGINT NOT NULL COMMENT '补考考试 ID',
  user_id BIGINT NOT NULL COMMENT '指定学生 ID',
  PRIMARY KEY (exam_id, user_id),
  CONSTRAINT fk_invitee_exam FOREIGN KEY (exam_id) REFERENCES exam(id),
  CONSTRAINT fk_invitee_user FOREIGN KEY (user_id) REFERENCES app_user(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='补考学生名单';

CREATE TABLE IF NOT EXISTS attempt (
  id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '答卷 ID',
  exam_id BIGINT NOT NULL COMMENT '考试 ID',
  student_id BIGINT NOT NULL COMMENT '学生 ID',
  started_ms BIGINT NOT NULL COMMENT '实际开始时间（UTC 毫秒时间戳）',
  deadline_ms BIGINT NOT NULL COMMENT '实际截止时间（UTC 毫秒时间戳）',
  submitted_ms BIGINT NULL COMMENT '交卷时间（UTC 毫秒时间戳）',
  state VARCHAR(20) NOT NULL COMMENT 'IN_PROGRESS / SUBMITTED / GRADED',
  score INT NOT NULL DEFAULT 0 COMMENT '总分',
  UNIQUE KEY uk_attempt_exam_student (exam_id, student_id),
  KEY idx_attempt_state_deadline (state, deadline_ms),
  KEY idx_attempt_student (student_id, state),
  CONSTRAINT fk_attempt_exam FOREIGN KEY (exam_id) REFERENCES exam(id),
  CONSTRAINT fk_attempt_student FOREIGN KEY (student_id) REFERENCES app_user(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='考试答卷';

CREATE TABLE IF NOT EXISTS response (
  attempt_id BIGINT NOT NULL COMMENT '答卷 ID',
  question_id BIGINT NOT NULL COMMENT '题目 ID',
  response_text TEXT NOT NULL COMMENT '学生作答文本',
  score INT NULL COMMENT '人工/最终得分，NULL 表示未评分',
  ai_score INT NULL COMMENT 'AI 建议分',
  ai_reason TEXT NULL COMMENT 'AI 评分理由',
  review_reason TEXT NULL COMMENT '人工复核理由',
  PRIMARY KEY (attempt_id, question_id),
  CONSTRAINT fk_response_attempt FOREIGN KEY (attempt_id) REFERENCES attempt(id),
  CONSTRAINT fk_response_question FOREIGN KEY (question_id) REFERENCES question(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='作答与评分明细';

CREATE TABLE IF NOT EXISTS audit_log (
  id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '日志 ID',
  actor_id BIGINT NULL COMMENT '操作人 ID，不设外键以便用户停用后仍可追溯',
  actor_role VARCHAR(20) NULL COMMENT '操作时的角色快照：ADMIN / TEACHER / STUDENT，匿名或系统为 NULL',
  action VARCHAR(64) NOT NULL COMMENT '操作类型',
  detail VARCHAR(300) NOT NULL COMMENT '简要详情',
  created_ms BIGINT NOT NULL COMMENT '时间（UTC 毫秒时间戳）',
  KEY idx_audit_action (action),
  KEY idx_audit_actor (actor_id, created_ms),
  KEY idx_audit_created (created_ms)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='操作审计日志';

CREATE TABLE IF NOT EXISTS system_config (
  config_key VARCHAR(64) PRIMARY KEY COMMENT '配置键：ai_base_url / ai_api_key / ai_model / ai_quota_5min',
  config_value VARCHAR(1000) NOT NULL COMMENT '配置值；未设置时回退环境变量',
  updated_ms BIGINT NOT NULL COMMENT '最后修改时间（UTC 毫秒时间戳）',
  updated_by BIGINT NULL COMMENT '最后修改人 ID（管理员）'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='系统运行配置（覆盖环境变量；AI 密钥只写不读）';
