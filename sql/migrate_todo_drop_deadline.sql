-- ============================================================
-- 删除 todo.deadline（该字段已废弃：前端不再录入/展示，后端不再读写）
-- 执行前务必先备份 todo 表，例如：
--   mysqldump --default-character-set=utf8mb4 -uroot -p****** my_cloud todo > todo_backup_YYYYMMDD.sql
-- ============================================================
ALTER TABLE `todo` DROP COLUMN `deadline`;
