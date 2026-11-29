package com.fyf.config;

import com.fyf.util.JwtUtil;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;

/**
 * 把配置项 {@code mycloud.jwt.secret}（可用环境变量 {@code MYCLOUD_JWT_SECRET} 覆盖）
 * 注入到 {@link JwtUtil}。
 * <p>
 * 未配置时不做任何事，{@link JwtUtil} 会继续使用内置默认密钥，
 * 这样存量 token 不受影响，没配该属性的服务也能正常启动。
 */
@Configuration
public class JwtSecretConfig {

    private static final Logger log = LoggerFactory.getLogger(JwtSecretConfig.class);

    @Value("${mycloud.jwt.secret:}")
    private String secret;

    @PostConstruct
    public void init() {
        if (secret == null || secret.isBlank()) {
            log.warn("mycloud.jwt.secret 未配置，JWT 使用内置默认密钥（仅适合本地开发）");
            return;
        }
        JwtUtil.configure(secret);
        log.info("JWT 密钥已从配置 mycloud.jwt.secret 加载");
    }
}
