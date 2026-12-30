-- 为冒烟脚本（scripts/http-smoke.py / browser-smoke.py）创建独立 MySQL 测试库。
-- 仅用于本地/测试环境，不要对生产库执行；用 MySQL 管理员账号执行一次：
--   mysql -u root -p < scripts/mysql-smoke-db.sql
-- 若应用账号不是 exam_app 或主机不是 127.0.0.1/localhost，请按实际账号修改授权语句。
CREATE DATABASE IF NOT EXISTS exam_smoke CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;

GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, INDEX, REFERENCES ON exam_smoke.* TO 'exam_app'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, INDEX, REFERENCES ON exam_smoke.* TO 'exam_app'@'localhost';

FLUSH PRIVILEGES;
SELECT 'exam_smoke database ready' AS status;
