-- 知衡 · 高校智能考试管理系统 —— 旧库增量升级脚本（MySQL 8.x，可重复执行）
-- 适用：数据库由旧版 schema.sql / mysql-init.sql 创建，需要补上课程班级、题目归属、考试范围、
--       日志角色、AI 配置等新增表、列、索引与外键。
-- 新库无需执行（应用启动时 schema.sql 会直接按最新结构建表；应用启动时 SchemaUpgrader 也会自动补列/补索引）。
-- 执行前请先备份数据库。
-- 用法：USE exam; SOURCE scripts/mysql-upgrade.sql; 或直接粘贴到 Navicat / 宝塔 SQL 窗口运行。
-- 说明：脚本不修改、不删除任何已有业务数据；旧数据中新增列保持为 NULL（表示共享/通用/未限定）。

SET @db = DATABASE();

-- ============================================================================
-- 0) 新增表：课程、教学班、班级学生、系统配置
-- ============================================================================
CREATE TABLE IF NOT EXISTS course (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  name VARCHAR(120) NOT NULL,
  description VARCHAR(500) NOT NULL DEFAULT '',
  active BOOLEAN NOT NULL DEFAULT TRUE,
  UNIQUE KEY uk_course_name (name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='课程';

CREATE TABLE IF NOT EXISTS teaching_class (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  course_id BIGINT NOT NULL,
  name VARCHAR(120) NOT NULL,
  teacher_id BIGINT NULL,
  active BOOLEAN NOT NULL DEFAULT TRUE,
  UNIQUE KEY uk_class_name (name),
  KEY idx_class_teacher (teacher_id),
  KEY idx_class_course (course_id),
  CONSTRAINT fk_class_course FOREIGN KEY (course_id) REFERENCES course(id),
  CONSTRAINT fk_class_teacher FOREIGN KEY (teacher_id) REFERENCES app_user(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='教学班';

CREATE TABLE IF NOT EXISTS class_student (
  class_id BIGINT NOT NULL,
  student_id BIGINT NOT NULL,
  PRIMARY KEY (class_id, student_id),
  KEY idx_class_student_student (student_id),
  CONSTRAINT fk_cs_class FOREIGN KEY (class_id) REFERENCES teaching_class(id),
  CONSTRAINT fk_cs_student FOREIGN KEY (student_id) REFERENCES app_user(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='教学班学生名单';

CREATE TABLE IF NOT EXISTS system_config (
  config_key VARCHAR(64) PRIMARY KEY,
  config_value VARCHAR(1000) NOT NULL,
  updated_ms BIGINT NOT NULL,
  updated_by BIGINT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='系统运行配置';

-- ============================================================================
-- 1) 旧表新增列
-- ============================================================================
-- 1.1 question.course_id：题目归属课程，NULL 为共享题库
SET @sql = IF(
  (SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = @db AND table_name = 'question' AND column_name = 'course_id') = 0,
  'ALTER TABLE question ADD COLUMN course_id BIGINT NULL COMMENT ''所属课程，NULL 为共享题库''',
  'SELECT ''question.course_id 已存在，跳过'' AS message');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 1.2 question.owner_id：题目创建者/归属教师
SET @sql = IF(
  (SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = @db AND table_name = 'question' AND column_name = 'owner_id') = 0,
  'ALTER TABLE question ADD COLUMN owner_id BIGINT NULL COMMENT ''创建者/归属教师 ID''',
  'SELECT ''question.owner_id 已存在，跳过'' AS message');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 1.3 paper.course_id：试卷归属课程，NULL 为通用试卷
SET @sql = IF(
  (SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = @db AND table_name = 'paper' AND column_name = 'course_id') = 0,
  'ALTER TABLE paper ADD COLUMN course_id BIGINT NULL COMMENT ''归属课程，NULL 为通用试卷''',
  'SELECT ''paper.course_id 已存在，跳过'' AS message');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 1.4 exam.course_id / exam.class_id：考试范围（NULL 表示通用/不限班级）
SET @sql = IF(
  (SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = @db AND table_name = 'exam' AND column_name = 'course_id') = 0,
  'ALTER TABLE exam ADD COLUMN course_id BIGINT NULL COMMENT ''所属课程，NULL 为通用考试''',
  'SELECT ''exam.course_id 已存在，跳过'' AS message');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = IF(
  (SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = @db AND table_name = 'exam' AND column_name = 'class_id') = 0,
  'ALTER TABLE exam ADD COLUMN class_id BIGINT NULL COMMENT ''限定教学班，NULL 为不限班级''',
  'SELECT ''exam.class_id 已存在，跳过'' AS message');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 1.5 audit_log.actor_role：操作时角色快照（管理员代管判断与日志角色列）
SET @sql = IF(
  (SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = @db AND table_name = 'audit_log' AND column_name = 'actor_role') = 0,
  'ALTER TABLE audit_log ADD COLUMN actor_role VARCHAR(20) NULL COMMENT ''操作时角色快照''',
  'SELECT ''audit_log.actor_role 已存在，跳过'' AS message');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- ============================================================================
-- 2) 查询索引（不存在的才创建）
-- ============================================================================
-- 2.1 attempt(state, deadline_ms)：超时交卷定时任务每 5 秒按状态和截止时间查一次。
SET @sql = IF(
  (SELECT COUNT(*) FROM information_schema.statistics
    WHERE table_schema = @db AND table_name = 'attempt' AND index_name = 'idx_attempt_state_deadline') = 0,
  'ALTER TABLE attempt ADD INDEX idx_attempt_state_deadline (state, deadline_ms)',
  'SELECT ''idx_attempt_state_deadline 已存在，跳过'' AS message');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 2.2 attempt(student_id, state)：学生考试列表与学情统计按学生和状态过滤。
SET @sql = IF(
  (SELECT COUNT(*) FROM information_schema.statistics
    WHERE table_schema = @db AND table_name = 'attempt' AND index_name = 'idx_attempt_student') = 0,
  'ALTER TABLE attempt ADD INDEX idx_attempt_student (student_id, state)',
  'SELECT ''idx_attempt_student 已存在，跳过'' AS message');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 2.3 audit_log(action)：统计报表按操作类型聚合 AI 出题/组卷/阅卷的成功与失败次数。
SET @sql = IF(
  (SELECT COUNT(*) FROM information_schema.statistics
    WHERE table_schema = @db AND table_name = 'audit_log' AND index_name = 'idx_audit_action') = 0,
  'ALTER TABLE audit_log ADD INDEX idx_audit_action (action)',
  'SELECT ''idx_audit_action 已存在，跳过'' AS message');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 2.4 audit_log(actor_id, created_ms) / (created_ms)：教师查看本人日志、管理员按时间倒序查看最近日志。
SET @sql = IF(
  (SELECT COUNT(*) FROM information_schema.statistics
    WHERE table_schema = @db AND table_name = 'audit_log' AND index_name = 'idx_audit_actor') = 0,
  'ALTER TABLE audit_log ADD INDEX idx_audit_actor (actor_id, created_ms)',
  'SELECT ''idx_audit_actor 已存在，跳过'' AS message');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = IF(
  (SELECT COUNT(*) FROM information_schema.statistics
    WHERE table_schema = @db AND table_name = 'audit_log' AND index_name = 'idx_audit_created') = 0,
  'ALTER TABLE audit_log ADD INDEX idx_audit_created (created_ms)',
  'SELECT ''idx_audit_created 已存在，跳过'' AS message');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 2.5 question(course_id) / question(owner_id)：教师题库范围过滤与归属查询。
SET @sql = IF(
  (SELECT COUNT(*) FROM information_schema.statistics
    WHERE table_schema = @db AND table_name = 'question' AND index_name = 'idx_question_course') = 0,
  'ALTER TABLE question ADD INDEX idx_question_course (course_id)',
  'SELECT ''idx_question_course 已存在，跳过'' AS message');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = IF(
  (SELECT COUNT(*) FROM information_schema.statistics
    WHERE table_schema = @db AND table_name = 'question' AND index_name = 'idx_question_owner') = 0,
  'ALTER TABLE question ADD INDEX idx_question_owner (owner_id)',
  'SELECT ''idx_question_owner 已存在，跳过'' AS message');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 2.6 paper(creator_id) / paper(course_id)：教师试卷范围过滤。
SET @sql = IF(
  (SELECT COUNT(*) FROM information_schema.statistics
    WHERE table_schema = @db AND table_name = 'paper' AND index_name = 'idx_paper_creator') = 0,
  'ALTER TABLE paper ADD INDEX idx_paper_creator (creator_id)',
  'SELECT ''idx_paper_creator 已存在，跳过'' AS message');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = IF(
  (SELECT COUNT(*) FROM information_schema.statistics
    WHERE table_schema = @db AND table_name = 'paper' AND index_name = 'idx_paper_course') = 0,
  'ALTER TABLE paper ADD INDEX idx_paper_course (course_id)',
  'SELECT ''idx_paper_course 已存在，跳过'' AS message');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 2.7 exam(creator_id) / exam(course_id)：教师考试范围过滤与课程统计。
SET @sql = IF(
  (SELECT COUNT(*) FROM information_schema.statistics
    WHERE table_schema = @db AND table_name = 'exam' AND index_name = 'idx_exam_creator') = 0,
  'ALTER TABLE exam ADD INDEX idx_exam_creator (creator_id)',
  'SELECT ''idx_exam_creator 已存在，跳过'' AS message');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = IF(
  (SELECT COUNT(*) FROM information_schema.statistics
    WHERE table_schema = @db AND table_name = 'exam' AND index_name = 'idx_exam_course') = 0,
  'ALTER TABLE exam ADD INDEX idx_exam_course (course_id)',
  'SELECT ''idx_exam_course 已存在，跳过'' AS message');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- ============================================================================
-- 3) 外键（已存在或存在孤儿数据时跳过，不修改既有数据）
-- ============================================================================
-- 3.1 exam.creator_id 外键
--    检查孤儿：SELECT e.id, e.title, e.creator_id FROM exam e LEFT JOIN app_user u ON u.id = e.creator_id WHERE u.id IS NULL;
SET @sql = IF(
  (SELECT COUNT(*) FROM information_schema.key_column_usage
    WHERE table_schema = @db AND table_name = 'exam' AND column_name = 'creator_id'
      AND referenced_table_name = 'app_user') = 0
  AND (SELECT COUNT(*) FROM exam e LEFT JOIN app_user u ON u.id = e.creator_id WHERE u.id IS NULL) = 0,
  'ALTER TABLE exam ADD CONSTRAINT fk_exam_creator FOREIGN KEY (creator_id) REFERENCES app_user(id)',
  'SELECT ''fk_exam_creator 已存在或存在孤儿 creator_id，已跳过'' AS message');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 3.2 exam.course_id → course(id)
SET @sql = IF(
  (SELECT COUNT(*) FROM information_schema.key_column_usage
    WHERE table_schema = @db AND table_name = 'exam' AND column_name = 'course_id'
      AND referenced_table_name = 'course') = 0
  AND (SELECT COUNT(*) FROM exam e LEFT JOIN course c ON c.id = e.course_id
    WHERE e.course_id IS NOT NULL AND c.id IS NULL) = 0,
  'ALTER TABLE exam ADD CONSTRAINT fk_exam_course FOREIGN KEY (course_id) REFERENCES course(id)',
  'SELECT ''fk_exam_course 已存在或存在无效 course_id，已跳过'' AS message');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 3.3 exam.class_id → teaching_class(id)
SET @sql = IF(
  (SELECT COUNT(*) FROM information_schema.key_column_usage
    WHERE table_schema = @db AND table_name = 'exam' AND column_name = 'class_id'
      AND referenced_table_name = 'teaching_class') = 0
  AND (SELECT COUNT(*) FROM exam e LEFT JOIN teaching_class tc ON tc.id = e.class_id
    WHERE e.class_id IS NOT NULL AND tc.id IS NULL) = 0,
  'ALTER TABLE exam ADD CONSTRAINT fk_exam_class FOREIGN KEY (class_id) REFERENCES teaching_class(id)',
  'SELECT ''fk_exam_class 已存在或存在无效 class_id，已跳过'' AS message');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 3.4 question.course_id → course(id)
SET @sql = IF(
  (SELECT COUNT(*) FROM information_schema.key_column_usage
    WHERE table_schema = @db AND table_name = 'question' AND column_name = 'course_id'
      AND referenced_table_name = 'course') = 0
  AND (SELECT COUNT(*) FROM question q LEFT JOIN course c ON c.id = q.course_id
    WHERE q.course_id IS NOT NULL AND c.id IS NULL) = 0,
  'ALTER TABLE question ADD CONSTRAINT fk_question_course FOREIGN KEY (course_id) REFERENCES course(id)',
  'SELECT ''fk_question_course 已存在或存在无效 course_id，已跳过'' AS message');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 3.5 question.owner_id → app_user(id)
SET @sql = IF(
  (SELECT COUNT(*) FROM information_schema.key_column_usage
    WHERE table_schema = @db AND table_name = 'question' AND column_name = 'owner_id'
      AND referenced_table_name = 'app_user') = 0
  AND (SELECT COUNT(*) FROM question q LEFT JOIN app_user u ON u.id = q.owner_id
    WHERE q.owner_id IS NOT NULL AND u.id IS NULL) = 0,
  'ALTER TABLE question ADD CONSTRAINT fk_question_owner FOREIGN KEY (owner_id) REFERENCES app_user(id)',
  'SELECT ''fk_question_owner 已存在或存在无效 owner_id，已跳过'' AS message');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 3.6 paper.course_id → course(id)
SET @sql = IF(
  (SELECT COUNT(*) FROM information_schema.key_column_usage
    WHERE table_schema = @db AND table_name = 'paper' AND column_name = 'course_id'
      AND referenced_table_name = 'course') = 0
  AND (SELECT COUNT(*) FROM paper p LEFT JOIN course c ON c.id = p.course_id
    WHERE p.course_id IS NOT NULL AND c.id IS NULL) = 0,
  'ALTER TABLE paper ADD CONSTRAINT fk_paper_course FOREIGN KEY (course_id) REFERENCES course(id)',
  'SELECT ''fk_paper_course 已存在或存在无效 course_id，已跳过'' AS message');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- ============================================================================
-- 4) 升级后说明
-- ============================================================================
-- · 旧库中的既有题目 course_id / owner_id 为 NULL：所有教师可见可用，仅管理员可修改；
--   如需把旧题分配给某位教师，可执行：
--   UPDATE question SET course_id = <课程ID>, owner_id = <教师ID> WHERE course_id IS NULL AND owner_id IS NULL;
-- · 旧库中的既有试卷、考试 course_id / class_id 为 NULL：按通用试卷/通用考试处理；
-- · 旧库中的既有账号未分配教学班：教师需管理员在“课程班级”中分配授课班级后，才能在教师端看到对应学生与统计；
-- · 旧库审计日志的 actor_role 为 NULL：日志中显示为“系统/匿名”，不影响其他功能。
