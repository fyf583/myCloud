package com.fyf.util;

import com.fyf.exception.BaseException;
import io.jsonwebtoken.*;
import io.jsonwebtoken.security.Keys;
import io.jsonwebtoken.security.SignatureException;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;

/**
 * JWT 工具类。
 * <p>
 * 密钥可以由外部注入：{@code com.fyf.config.JwtSecretConfig} 启动时读取配置项
 * {@code mycloud.jwt.secret}（环境变量 {@code MYCLOUD_JWT_SECRET} 可覆盖）并调用
 * {@link #configure(String)}；没配置时回退到 {@link #DEFAULT_SECRET}，
 * 保证历史签发的 token 仍然能解析，不会把已登录用户踢下线。
 */
public class JwtUtil {

    /** 内置默认密钥：仅用于本地开发，生产环境请用 mycloud.jwt.secret / MYCLOUD_JWT_SECRET 覆盖 */
    public static final String DEFAULT_SECRET = "woshidachengxuyuanussicforever999hekurmnhn";

    private static final long EXPIRATION_TIME = 7 * 24 * 60 * 60 * 1000;

    private static volatile String secret = DEFAULT_SECRET;

    private static volatile SecretKey KEY = Keys.hmacShaKeyFor(DEFAULT_SECRET.getBytes(StandardCharsets.UTF_8));

    private JwtUtil() {
    }

    /** 由配置注入密钥；传空则保持当前密钥（默认值）不变 */
    public static void configure(String newSecret) {
        if (newSecret == null || newSecret.isBlank()) {
            return;
        }
        String trimmed = newSecret.trim();
        KEY = Keys.hmacShaKeyFor(trimmed.getBytes(StandardCharsets.UTF_8));
        secret = trimmed;
    }

    /** 当前生效的密钥（排查用，不要打印到业务日志） */
    public static String getSecret() {
        return secret;
    }

    public static String createToken(Long userId){
        Date now = new Date();
        Date expiryDate = new Date(now.getTime() + EXPIRATION_TIME);
        return Jwts.builder()
                .setSubject(userId.toString())
                .setIssuedAt(now)
                .setExpiration(expiryDate)
                .signWith(KEY, SignatureAlgorithm.HS256)
                .compact();
    }

    public static Claims parseToken(String token){
        try{
            Jws<Claims> jws = Jwts.parserBuilder()
                    .setSigningKey(KEY)
                    .build()
                    .parseClaimsJws(token);
            return jws.getBody();
        }catch (ExpiredJwtException e){
            throw new BaseException("token expired");
        }catch (SignatureException e){
            throw new BaseException("token signature error");
        }catch (Exception e){
            throw new BaseException("token error");
        }
    }

    public static Long getUserIdFromToken(String token){
        Claims claims = parseToken(token);
        return Long.parseLong(claims.getSubject());
    }

    public static boolean validateToken(String token){
        try{
            parseToken(token);
            return true;
        }catch (ExpiredJwtException e){
            // token过期
            return false;
        }catch (MalformedJwtException e){
            // token格式错误
            return false;
        }catch (SignatureException e){
            // 签名被篡改
            return false;
        }catch (Exception e){
            return false;
        }
    }
}
