-- ============================================================
-- myCloud 建表脚本（MySQL 8.0）
-- 使用方式：
--   mysql -uroot -p < sql/my_cloud.sql
-- 说明：
--   1. create_time / update_time 由服务端 AutoFill 切面填充，不设数据库默认值；
--   2. status 统一约定：1 正常，2 已删除（软删除）；
--   3. user_id 由网关鉴权后透传的 X-User-Id 写入，业务层不接受前端传入。
-- ============================================================

CREATE DATABASE IF NOT EXISTS `my_cloud` DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
USE `my_cloud`;

-- ------------------------------------------------------------
-- 用户
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `user` (
  `id` int NOT NULL AUTO_INCREMENT,
  `username` varchar(20) NOT NULL,
  `password` varchar(100) NOT NULL COMMENT 'BCrypt 密文，长度必须 >= 60',
  `email` varchar(100) NOT NULL COMMENT '邮箱（注册时填写，格式由服务端校验）',
  `status` int NOT NULL DEFAULT '1',
  `create_time` datetime NOT NULL,
  `update_time` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `user_pk` (`username`),
  UNIQUE KEY `uk_user_email` (`email`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ------------------------------------------------------------
-- 留言
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `message` (
  `id` int NOT NULL AUTO_INCREMENT,
  `user_id` int NOT NULL,
  `message` varchar(500) NOT NULL,
  `status` int NOT NULL DEFAULT '1',
  `create_time` datetime NOT NULL,
  `update_time` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `message_create_time_id_index` (`create_time`,`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ------------------------------------------------------------
-- 笔记 / 笔记分组
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `note` (
  `id` int NOT NULL AUTO_INCREMENT,
  `user_id` int NOT NULL,
  `note` text NOT NULL,
  `type_id` int DEFAULT NULL COMMENT '所属分组 id，NULL 表示未分组',
  `status` int NOT NULL DEFAULT '1',
  `create_time` datetime NOT NULL,
  `update_time` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_note_create_time` (`create_time`),
  KEY `idx_note_type_id` (`type_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `note_group` (
  `id` int NOT NULL AUTO_INCREMENT,
  `user_id` int NOT NULL,
  `group_name` varchar(50) NOT NULL,
  `status` int NOT NULL DEFAULT '1',
  `create_time` datetime NOT NULL,
  `update_time` datetime DEFAULT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ------------------------------------------------------------
-- 日记
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `diary` (
  `id` int NOT NULL AUTO_INCREMENT,
  `user_id` int NOT NULL,
  `diary` text NOT NULL,
  `status` int NOT NULL DEFAULT '1',
  `create_time` datetime NOT NULL,
  `update_time` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_diary_create_time` (`create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ------------------------------------------------------------
-- 相册：文件落盘，表里只存相对网关的访问地址
--   url 形如 /album/file/{uuid}.jpg，真实文件在 mycloud.album.storage-path 目录下
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `album` (
  `id` int NOT NULL AUTO_INCREMENT,
  `user_id` int NOT NULL,
  `photo_name` varchar(100) NOT NULL COMMENT '照片名称',
  `description` varchar(255) DEFAULT NULL COMMENT '照片描述',
  `url` varchar(255) NOT NULL COMMENT '访问地址（相对网关：/album/file/xxx.jpg）',
  `status` int NOT NULL DEFAULT '1' COMMENT '1 正常、2 已删除',
  `create_time` datetime NOT NULL COMMENT '上传时间',
  `update_time` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_album_user_create_time` (`user_id`,`create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ------------------------------------------------------------
-- 待做日程：status 0 未完成 / 1 已完成 / 2 已删除
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `todo` (
  `id` int NOT NULL AUTO_INCREMENT,
  `user_id` int NOT NULL,
  `content` varchar(200) NOT NULL COMMENT '待做内容',
  `deadline` datetime DEFAULT NULL COMMENT '截止时间，可为空',
  `status` int NOT NULL DEFAULT '0' COMMENT '0 未完成、1 已完成、2 已删除',
  `create_time` datetime NOT NULL,
  `update_time` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_todo_user_create_time` (`user_id`,`create_time`),
  KEY `idx_todo_status` (`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ------------------------------------------------------------
-- 文件分享：落盘文件名 stored_name 是 UUID，下载地址不可枚举
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `file` (
  `id` int NOT NULL AUTO_INCREMENT,
  `user_id` int NOT NULL,
  `file_name` varchar(150) NOT NULL COMMENT '展示用文件名',
  `description` varchar(255) DEFAULT NULL COMMENT '文件描述',
  `size` bigint NOT NULL DEFAULT '0' COMMENT '文件大小（字节）',
  `stored_name` varchar(80) NOT NULL COMMENT '磁盘文件名（UUID.ext）',
  `status` int NOT NULL DEFAULT '1' COMMENT '1 正常、2 已删除',
  `create_time` datetime NOT NULL COMMENT '上传时间',
  `update_time` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_file_stored_name` (`stored_name`),
  KEY `idx_file_user_create_time` (`user_id`,`create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ------------------------------------------------------------
-- 我的歌单：只记录歌曲信息（序号 / 歌名 / 歌手 / 导入时间），不存音频文件
--   列表按 create_time 的年月分组展示，sort_no 是图片里的序号（没有则按导入顺序）
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `song` (
  `id` int NOT NULL AUTO_INCREMENT,
  `user_id` int NOT NULL,
  `sort_no` int NOT NULL DEFAULT '0' COMMENT '序号（批量导入时取图片中的序号，未提供则按导入顺序）',
  `song_name` varchar(100) NOT NULL COMMENT '歌曲名称',
  `singer` varchar(50) DEFAULT NULL COMMENT '歌手',
  `status` int NOT NULL DEFAULT '1' COMMENT '1 正常、2 已删除',
  `create_time` datetime NOT NULL COMMENT '导入时间（用于按年月分组）',
  `update_time` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_song_user_create_time` (`user_id`,`create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
