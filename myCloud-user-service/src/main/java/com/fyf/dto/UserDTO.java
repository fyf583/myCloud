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

    /** 头像：data URL（存 Redis），没有头像时为 null，前端降级显示账号首字母 */
    private String avatar;
}
