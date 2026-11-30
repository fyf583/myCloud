-- ============================================================
-- song 表结构变更：去掉音频地址 url，新增序号 sort_no（2026-11-29）
-- ⚠️ 本脚本已被取代：sort_no 已于 2026-11-30 删除，序号改用主键 id，
--    见 sql/migrate_song_drop_sort_no.sql。本文件仅作历史变更记录保留。
-- 执行方式：mysql -uroot -p my_cloud < migrate_song_sort_no.sql
-- 说明：歌单只记录 序号 / 歌名 / 歌手 / 导入时间，不再存音频、不可播放
-- ============================================================
USE `my_cloud`;

-- 1) 新增序号列（已在则跳过执行本行）
ALTER TABLE `song` ADD COLUMN `sort_no` int NOT NULL DEFAULT '0'
    COMMENT '序号（批量导入时取图片中的序号，未提供则按导入顺序）' AFTER `user_id`;

-- 2) 历史数据：按 id 顺序补一个序号，避免全是 0
SET @rn := 0;
UPDATE `song` SET `sort_no` = (@rn := @rn + 1) ORDER BY `user_id`, `id`;

-- 3) 删除音频地址列
ALTER TABLE `song` DROP COLUMN `url`;

-- 4) 校验
SHOW CREATE TABLE `song`;
