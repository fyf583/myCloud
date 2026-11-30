package com.fyf.constant;

/**
 * Redis key 统一前缀。
 * <p>
 * 写入方在 user-service（登录 / 验证码 / 头像），读取方还有网关（校验会话是否仍然有效），
 * 所以前缀必须集中在这里，避免两处各写一份字符串后不一致。
 */
public final class RedisKeys {

    /** 登录 token：{@code login:token:{userId}} = JWT 字符串，TTL 7 天 */
    public static final String LOGIN_TOKEN_PREFIX = "login:token:";

    /** 登录验证码：{@code login:captcha:{captchaKey}} = 验证码答案，TTL 5 分钟 */
    public static final String LOGIN_CAPTCHA_PREFIX = "login:captcha:";

    /** 用户头像：{@code user:avatar:{userId}} = data URL，不设 TTL */
    public static final String USER_AVATAR_PREFIX = "user:avatar:";

    /** 顶栏公告：{@code notice:list} = JSON 数组（最多 3 条，每条 ≤200 字），不设 TTL */
    public static final String NOTICE_LIST = "notice:list";

    /** 登录失败计数：{@code login:fail:{username}} = 次数，TTL 10 分钟 */
    public static final String LOGIN_FAIL_PREFIX = "login:fail:";

    private RedisKeys() {
    }
}
