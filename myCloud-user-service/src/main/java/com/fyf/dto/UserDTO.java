package com.fyf.dto;

import lombok.Data;

/**
 * 当前登录用户资料（/user/me 返回），刻意不包含 password
 */
@Data
public class UserDTO {
    private Long id;

    private String username;

    private String email;

    /** 个人介绍（可为空，前端在首页资料卡展示） */
    private String bio;

    /** 头像：data URL（存 Redis），没有头像时为 null，前端降级显示账号首字母 */
    private String avatar;

    /**
     * 是否站长：true 时前端才显示写操作按钮。
     * 注意这只是前端展示用的提示，真正的权限由网关 403 控制。
     */
    private Boolean owner;
}
