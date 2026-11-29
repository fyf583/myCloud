-- ============================================================
-- song 表结构变更：新增封面字段 cover（2026-11-29）
-- 执行方式：mysql --default-character-set=utf8mb4 -uroot -p my_cloud < migrate_song_cover.sql
-- 说明：cover 存图片链接（http/https）或前端压缩后的小尺寸 data URL；
--       NULL 表示没有封面，列表里显示空白
-- ============================================================
USE `my_cloud`;

ALTER TABLE `song`
  ADD COLUMN `cover` text NULL COMMENT '歌曲封面：图片链接或小尺寸 data URL，NULL 表示显示空白' AFTER `singer`;

SHOW CREATE TABLE `song`;
