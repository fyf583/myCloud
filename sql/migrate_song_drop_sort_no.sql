-- ============================================================
-- song 表：删掉 sort_no，序号直接用主键 id（2026-11-30）
-- 背景：sort_no 由程序统计（max+1），删除后不会重排、序号会出现空洞；
--       改成直接用自增主键 id 当序号，并把历史 id 按导入时间压实成 1..N。
-- 备份：mysqldump --default-character-set=utf8mb4 -uroot -p my_cloud song > song_backup.sql
-- 执行：mysql --default-character-set=utf8mb4 -uroot -p my_cloud < migrate_song_drop_sort_no.sql
-- ============================================================
USE `my_cloud`;

-- 1) 把 id 整体挪开，避免重排过程中主键相撞（例如 28..32 -> 1028..1032）
UPDATE `song` SET `id` = `id` + 1000;

-- 2) 按导入时间压实成 1..N（同一时间按原 id 顺序），序号从此就是 id
CREATE TEMPORARY TABLE `tmp_song_order` (
    `id` bigint NOT NULL PRIMARY KEY,
    `rn` int NOT NULL
);
INSERT INTO `tmp_song_order` (`id`, `rn`)
SELECT `id`, ROW_NUMBER() OVER (ORDER BY `create_time` ASC, `id` ASC) FROM `song`;

UPDATE `song` s
JOIN `tmp_song_order` t ON t.`id` = s.`id`
SET s.`id` = t.`rn`;

DROP TEMPORARY TABLE `tmp_song_order`;

-- 3) 删掉不再需要的 sort_no 列
ALTER TABLE `song` DROP COLUMN `sort_no`;

-- 4) 让自增从「当前最大 id + 1」继续（写 1 会被 MySQL 自动抬到 max(id)+1）
ALTER TABLE `song` AUTO_INCREMENT = 1;

-- 5) 校验
SELECT `id`, `song_name`, `singer`, `status`, `create_time` FROM `song` ORDER BY `id`;
SHOW CREATE TABLE `song`;
