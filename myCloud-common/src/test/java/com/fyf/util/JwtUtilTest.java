package com.fyf.util;

import com.fyf.exception.BaseException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * JWT 单测：签发/解析、签名篡改、格式错误、过期。
 * <p>
 * JwtUtil 的密钥是静态的，测试之间必须复位，否则后面的用例会被前一个改掉的密钥影响。
 */
class JwtUtilTest {

    @AfterEach
    void resetSecret() {
        JwtUtil.configure(JwtUtil.DEFAULT_SECRET);
    }

    @Test
    void createTokenAndParseRoundTrip() {
        String token = JwtUtil.createToken(42L);

        assertThat(JwtUtil.getUserIdFromToken(token)).isEqualTo(42L);
        assertThat(JwtUtil.validateToken(token)).isTrue();
    }

    @Test
    void tamperedSignatureIsRejected() {
        String token = JwtUtil.createToken(1L);
        char[] chars = token.toCharArray();
        // 改签名中间的一位，保证解出来的签名字节真的变了（改最后一位可能只动到 padding 位）
        int index = chars.length - 10;
        chars[index] = chars[index] == 'A' ? 'B' : 'A';
        String tampered = new String(chars);

        assertThatThrownBy(() -> JwtUtil.parseToken(tampered))
                .isInstanceOf(BaseException.class)
                .hasMessage("token signature error");
        assertThat(JwtUtil.validateToken(tampered)).isFalse();
    }

    @Test
    void malformedTokenIsRejected() {
        assertThatThrownBy(() -> JwtUtil.parseToken("not.a.jwt"))
                .isInstanceOf(BaseException.class)
                .hasMessage("token error");
        assertThat(JwtUtil.validateToken("not.a.jwt")).isFalse();
    }

    @Test
    void expiredTokenIsRejected() {
        SecretKey key = Keys.hmacShaKeyFor(JwtUtil.DEFAULT_SECRET.getBytes(StandardCharsets.UTF_8));
        long now = System.currentTimeMillis();
        String expired = Jwts.builder()
                .setSubject("1")
                .setIssuedAt(new Date(now - 60_000))
                .setExpiration(new Date(now - 30_000))
                .signWith(key, SignatureAlgorithm.HS256)
                .compact();

        assertThatThrownBy(() -> JwtUtil.parseToken(expired))
                .isInstanceOf(BaseException.class)
                .hasMessage("token expired");
        assertThat(JwtUtil.validateToken(expired)).isFalse();
    }

    @Test
    void changingSecretInvalidatesOldTokens() {
        String token = JwtUtil.createToken(7L);

        JwtUtil.configure("mycloud-unit-test-secret-abcdefghijklmnopqrstuvwxyz");
        assertThatThrownBy(() -> JwtUtil.parseToken(token)).isInstanceOf(BaseException.class);

        JwtUtil.configure(JwtUtil.DEFAULT_SECRET);
        assertThat(JwtUtil.getUserIdFromToken(token)).isEqualTo(7L);
    }
}
