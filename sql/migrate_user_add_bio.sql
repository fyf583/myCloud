-- ============================================================
-- 用户个人介绍（首页资料卡邮箱下面展示，可在“修改个人信息”里编辑）
-- 执行前建议先备份 user 表：
--   mysqldump --default-character-set=utf8mb4 -uroot -p****** my_cloud user > user_backup_YYYYMMDD.sql
-- ============================================================
ALTER TABLE `user` ADD COLUMN `bio` varchar(200) DEFAULT NULL COMMENT '个人介绍' AFTER `email`;
