-- ============================================================
-- 回退：删除 song 表的封面列（2026-11-29）
-- 执行方式：mysql --default-character-set=utf8mb4 -uroot -p my_cloud < migrate_song_drop_cover.sql
-- 说明：歌单不需要封面，只保留 序号 / 歌名 / 歌手 / 导入时间
-- ============================================================
USE `my_cloud`;

ALTER TABLE `song` DROP COLUMN `cover`;

SHOW CREATE TABLE `song`;
