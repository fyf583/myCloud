-- ============================================================
-- myCloud 建表脚本（MySQL 8.0）
-- 使用方式：
--   mysql -uroot -p < sql/my_cloud.sql
-- 说明：
--   1. create_time / update_time 由服务端 AutoFill 切面填充，不设数据库默认值；
--   2. status 统一约定：1 正常，2 已删除（软删除）；
--   3. 除 user 表外，业务表都不再保存 user_id；登录态仍由网关校验（token -> X-User-Id 透传），
--      用户端只保留「发送留言」，其余模块由开发端维护。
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
  `bio` varchar(200) DEFAULT NULL COMMENT '个人介绍（首页资料卡展示，可在修改个人信息里编辑）',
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
  `message` varchar(500) NOT NULL,
  `status` int NOT NULL DEFAULT '1',
  `create_time` datetime NOT NULL,
  `update_time` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `message_create_time_id_index` (`create_time`,`id`),
  KEY `idx_message_status_ct_id` (`status`,`create_time`,`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ------------------------------------------------------------
-- 笔记 / 笔记分组
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `note` (
  `id` int NOT NULL AUTO_INCREMENT,
  `note` text NOT NULL,
  `type_id` int DEFAULT NULL COMMENT '所属分组 id，NULL 表示未分组',
  `status` int NOT NULL DEFAULT '1',
  `create_time` datetime NOT NULL,
  `update_time` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_note_create_time` (`create_time`),
  KEY `idx_note_type_id` (`type_id`),
  KEY `idx_note_status_ct_id` (`status`,`create_time`,`id`),
  KEY `idx_note_type_status_ct_id` (`type_id`,`status`,`create_time`,`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `note_group` (
  `id` int NOT NULL AUTO_INCREMENT,
  `group_name` varchar(50) NOT NULL,
  `status` int NOT NULL DEFAULT '1',
  `create_time` datetime NOT NULL,
  `update_time` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_note_group_status_ct_id` (`status`,`create_time`,`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ------------------------------------------------------------
-- 日记
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `diary` (
  `id` int NOT NULL AUTO_INCREMENT,
  `diary` text NOT NULL,
  `status` int NOT NULL DEFAULT '1',
  `create_time` datetime NOT NULL,
  `update_time` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_diary_create_time` (`create_time`),
  KEY `idx_diary_status_ct_id` (`status`,`create_time`,`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ------------------------------------------------------------
-- 相册：文件落盘，表里只存相对网关的访问地址
--   url 形如 /album/file/{uuid}.jpg，真实文件在 mycloud.album.storage-path 目录下
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `album` (
  `id` int NOT NULL AUTO_INCREMENT,
  `photo_name` varchar(100) NOT NULL COMMENT '照片名称',
  `description` varchar(255) DEFAULT NULL COMMENT '照片描述',
  `url` varchar(255) NOT NULL COMMENT '访问地址（相对网关：/album/file/xxx.jpg）',
  `status` int NOT NULL DEFAULT '1' COMMENT '1 正常、2 已删除',
  `create_time` datetime NOT NULL COMMENT '上传时间',
  `update_time` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_album_create_time` (`create_time`),
  KEY `idx_album_status_ct_id` (`status`,`create_time`,`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ------------------------------------------------------------
-- 待做日程：status 0 未完成 / 1 已完成 / 2 已删除
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `todo` (
  `id` int NOT NULL AUTO_INCREMENT,
  `content` varchar(200) NOT NULL COMMENT '待做内容',
  `status` int NOT NULL DEFAULT '0' COMMENT '0 未完成、1 已完成、2 已删除',
  `create_time` datetime NOT NULL,
  `update_time` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_todo_create_time` (`create_time`),
  KEY `idx_todo_status` (`status`),
  KEY `idx_todo_status_ct_id` (`status`,`create_time`,`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ------------------------------------------------------------
-- 文件分享：落盘文件名 stored_name 是 UUID，下载地址不可枚举
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `file` (
  `id` int NOT NULL AUTO_INCREMENT,
  `file_name` varchar(150) NOT NULL COMMENT '展示用文件名',
  `description` varchar(255) DEFAULT NULL COMMENT '文件描述',
  `size` bigint NOT NULL DEFAULT '0' COMMENT '文件大小（字节）',
  `stored_name` varchar(80) NOT NULL COMMENT '磁盘文件名（UUID.ext）',
  `status` int NOT NULL DEFAULT '1' COMMENT '1 正常、2 已删除',
  `create_time` datetime NOT NULL COMMENT '上传时间',
  `update_time` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_file_stored_name` (`stored_name`),
  KEY `idx_file_create_time` (`create_time`),
  KEY `idx_file_status_ct_id` (`status`,`create_time`,`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ------------------------------------------------------------
-- 我的歌单：只记录歌曲信息（歌名 / 歌手 / 导入时间），不存音频文件、不存封面
--   序号直接用自增主键 id（sort_no 已废弃删除），列表按 create_time 的年月分组、倒序
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `song` (
  `id` int NOT NULL AUTO_INCREMENT,
  `song_name` varchar(100) NOT NULL COMMENT '歌曲名称',
  `singer` varchar(50) DEFAULT NULL COMMENT '歌手',
  `status` int NOT NULL DEFAULT '1' COMMENT '1 正常、2 已删除',
  `create_time` datetime NOT NULL COMMENT '导入时间（用于按年月分组）',
  `update_time` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_song_create_time` (`create_time`),
  KEY `idx_song_status_ct_id` (`status`,`create_time`,`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
