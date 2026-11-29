-- ============================================================
-- 去掉业务表的 user_id（2026-11-29）
-- 背景：用户端只保留「发送留言」，其余模块由开发端维护，不再区分用户
-- 执行方式：mysql --default-character-set=utf8mb4 -uroot -p my_cloud < migrate_drop_user_id.sql
-- 说明：user 表保留；其余 8 张表删除 user_id，并把 (user_id, create_time) 索引改为 (create_time)
-- ============================================================
USE `my_cloud`;

-- 没有 user_id 索引的 4 张表：直接删列
ALTER TABLE `message`    DROP COLUMN `user_id`;
ALTER TABLE `note`       DROP COLUMN `user_id`;
ALTER TABLE `note_group` DROP COLUMN `user_id`;
ALTER TABLE `diary`      DROP COLUMN `user_id`;

-- 有 (user_id, create_time) 联合索引的 4 张表：删索引 -> 删列 -> 建 create_time 索引
ALTER TABLE `album` DROP INDEX `idx_album_user_create_time`, DROP COLUMN `user_id`,
    ADD KEY `idx_album_create_time` (`create_time`);

ALTER TABLE `todo` DROP INDEX `idx_todo_user_create_time`, DROP COLUMN `user_id`,
    ADD KEY `idx_todo_create_time` (`create_time`);

ALTER TABLE `file` DROP INDEX `idx_file_user_create_time`, DROP COLUMN `user_id`,
    ADD KEY `idx_file_create_time` (`create_time`);

ALTER TABLE `song` DROP INDEX `idx_song_user_create_time`, DROP COLUMN `user_id`,
    ADD KEY `idx_song_create_time` (`create_time`);

-- 校验：确认除 user 表外已无 user_id 列
SELECT table_name, column_name
FROM information_schema.columns
WHERE table_schema = 'my_cloud' AND column_name = 'user_id'
ORDER BY table_name;
