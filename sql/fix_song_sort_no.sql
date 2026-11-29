-- ============================================================
-- 按导入时间（create_time）升序重排 song.sort_no（2026-11-29）
-- 用途：手工改过 create_time（例如回填历史歌单）后，
--       让序号重新符合「早添加的序号更小」，与时间线倒序展示一致。
-- 执行方式：mysql --default-character-set=utf8mb4 -uroot -p my_cloud < fix_song_sort_no.sql
-- ============================================================
USE `my_cloud`;

UPDATE `song` s
JOIN (
    SELECT `id`,
           ROW_NUMBER() OVER (PARTITION BY `user_id` ORDER BY `create_time` ASC, `id` ASC) AS rn
    FROM `song`
    WHERE `status` = 1
) t ON t.`id` = s.`id`
SET s.`sort_no` = t.rn
WHERE s.`status` = 1;

SELECT `sort_no`, `song_name`, `singer`, `create_time`
FROM `song`
WHERE `status` = 1
ORDER BY `user_id`, `sort_no`;
