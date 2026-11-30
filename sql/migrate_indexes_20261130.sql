-- ============================================================
-- 2026-11-30 列表查询复合索引
-- 背景：所有列表都是「status 过滤 + create_time desc, id desc 游标分页」，
--       原来的单列索引无法同时覆盖过滤与排序，数据量上来后会 filesort / 回表。
-- 执行：mysql -uroot -p my_cloud < sql/migrate_indexes_20261130.sql
-- 幂等：MySQL 的 ADD INDEX 不支持 IF NOT EXISTS，重复执行会提示 Duplicate key name，属正常。
-- ============================================================
USE `my_cloud`;

ALTER TABLE `message`    ADD INDEX `idx_message_status_ct_id` (`status`, `create_time`, `id`);
ALTER TABLE `note`       ADD INDEX `idx_note_status_ct_id` (`status`, `create_time`, `id`),
                         ADD INDEX `idx_note_type_status_ct_id` (`type_id`, `status`, `create_time`, `id`);
ALTER TABLE `note_group` ADD INDEX `idx_note_group_status_ct_id` (`status`, `create_time`, `id`);
ALTER TABLE `diary`      ADD INDEX `idx_diary_status_ct_id` (`status`, `create_time`, `id`);
ALTER TABLE `album`      ADD INDEX `idx_album_status_ct_id` (`status`, `create_time`, `id`);
ALTER TABLE `todo`       ADD INDEX `idx_todo_status_ct_id` (`status`, `create_time`, `id`);
ALTER TABLE `file`       ADD INDEX `idx_file_status_ct_id` (`status`, `create_time`, `id`);
ALTER TABLE `song`       ADD INDEX `idx_song_status_ct_id` (`status`, `create_time`, `id`);
