-- ============================================================
-- user 表结构变更：phone -> email（2026-11-29）
-- 执行方式：mysql -uroot -p my_cloud < migrate_user_email.sql
-- 注意：先备份，再执行；本脚本会删除 phone 列
-- ============================================================
USE `my_cloud`;

-- 1) 新增 email 列（先允许 NULL，方便回填历史数据）
ALTER TABLE `user` ADD COLUMN `email` varchar(100) NULL COMMENT '邮箱（注册时填写，格式由服务端校验）' AFTER `password`;

-- 2) 回填已有账号（当前只有 id=1 这一条）
UPDATE `user` SET `email` = 'fyf58333@qq.com' WHERE `id` = 1 AND (`email` IS NULL OR `email` = '');

-- 3) 收紧为非空 + 唯一
ALTER TABLE `user` MODIFY COLUMN `email` varchar(100) NOT NULL COMMENT '邮箱（注册时填写，格式由服务端校验）',
                   ADD UNIQUE KEY `uk_user_email` (`email`);

-- 4) 删除 phone 列
ALTER TABLE `user` DROP COLUMN `phone`;

-- 5) 校验
SELECT `id`, `username`, `email`, `status` FROM `user`;
