package com.fyf.filter;

import com.fyf.util.JwtUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.ReactiveValueOperations;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 网关鉴权过滤器单测：白名单放行、缺 token 401、会话失效 401、Redis 异常 503、正常透传 X-User-Id。
 * <p>
 * 用 MockServerWebExchange + Mock Redis，不启动容器、不连真实 Redis。
 */
class AuthGlobalFilterTest {

    private static final String TOKEN_HEADER = "token";
    private static final String USER_ID_HEADER = "X-User-Id";

    private ReactiveValueOperations<String, String> valueOps;
    private AuthGlobalFilter filter;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        ReactiveStringRedisTemplate redis = mock(ReactiveStringRedisTemplate.class);
        valueOps = mock(ReactiveValueOperations.class);
        when(redis.opsForValue()).thenReturn(valueOps);
        filter = new AuthGlobalFilter(redis, 1L);
    }

    /** 记录链路是否被放行，并记录下游收到的 X-User-Id */
    private static class RecordingChain implements GatewayFilterChain {
        final AtomicBoolean invoked = new AtomicBoolean(false);
        final AtomicReference<String> userId = new AtomicReference<>();

        @Override
        public Mono<Void> filter(ServerWebExchange exchange) {
            invoked.set(true);
            userId.set(exchange.getRequest().getHeaders().getFirst(USER_ID_HEADER));
            return Mono.empty();
        }
    }

    private static MockServerWebExchange exchange(HttpMethod method, String path) {
        return MockServerWebExchange.from(MockServerHttpRequest.method(method, path).build());
    }

    @Test
    void corsPreflightPassesThrough() {
        RecordingChain chain = new RecordingChain();

        filter.filter(exchange(HttpMethod.OPTIONS, "/user/me"), chain).block();

        assertThat(chain.invoked).isTrue();
    }

    @Test
    void whitelistPathsPassThroughWithoutToken() {
        for (String path : new String[]{"/auth/login", "/auth/register", "/auth/captcha",
                "/album/file/abc.png", "/actuator/health"}) {
            RecordingChain chain = new RecordingChain();
            ServerWebExchange ex = exchange(HttpMethod.GET, path);

            filter.filter(ex, chain).block();

            assertThat(chain.invoked).as("应放行 %s", path).isTrue();
            assertThat(ex.getResponse().getStatusCode()).as("%s 不应被拦截", path).isNull();
        }
    }

    @Test
    void missingTokenReturns401() {
        RecordingChain chain = new RecordingChain();
        ServerWebExchange ex = exchange(HttpMethod.GET, "/user/me");

        filter.filter(ex, chain).block();

        assertThat(chain.invoked).isFalse();
        assertThat(ex.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void invalidTokenReturns401() {
        RecordingChain chain = new RecordingChain();
        ServerWebExchange ex = MockServerWebExchange.from(
                MockServerHttpRequest.get("/user/me").header(TOKEN_HEADER, "not-a-jwt").build());

        filter.filter(ex, chain).block();

        assertThat(chain.invoked).isFalse();
        assertThat(ex.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void sessionMismatchReturns401() {
        String token = JwtUtil.createToken(1L);
        when(valueOps.get(anyString())).thenReturn(Mono.just("token-from-other-device"));
        RecordingChain chain = new RecordingChain();
        ServerWebExchange ex = MockServerWebExchange.from(
                MockServerHttpRequest.get("/user/me").header(TOKEN_HEADER, token).build());

        filter.filter(ex, chain).block();

        assertThat(chain.invoked).isFalse();
        assertThat(ex.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void redisFailureReturns503() {
        String token = JwtUtil.createToken(1L);
        when(valueOps.get(anyString())).thenReturn(Mono.error(new IllegalStateException("redis down")));
        RecordingChain chain = new RecordingChain();
        ServerWebExchange ex = MockServerWebExchange.from(
                MockServerHttpRequest.get("/user/me").header(TOKEN_HEADER, token).build());

        filter.filter(ex, chain).block();

        assertThat(chain.invoked).isFalse();
        assertThat(ex.getResponse().getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    }

    @Test
    void validSessionForwardsUserIdHeader() {
        String token = JwtUtil.createToken(42L);
        when(valueOps.get("login:token:42")).thenReturn(Mono.just(token));
        RecordingChain chain = new RecordingChain();
        ServerWebExchange ex = MockServerWebExchange.from(
                MockServerHttpRequest.get("/user/me").header(TOKEN_HEADER, token)
                        // 客户端伪造的 X-User-Id 必须被网关覆盖
                        .header(USER_ID_HEADER, "999").build());

        filter.filter(ex, chain).block();

        assertThat(chain.invoked).isTrue();
        assertThat(chain.userId.get()).isEqualTo("42");
        assertThat(ex.getResponse().getStatusCode()).isNull();
    }

    /* ---------------- 三级权限：游客 / 登录 / 站长 ---------------- */

    @Test
    void guestCanReadContent() {
        RecordingChain chain = new RecordingChain();
        ServerWebExchange ex = exchange(HttpMethod.GET, "/note");

        filter.filter(ex, chain).block();

        assertThat(chain.invoked).isTrue();
        assertThat(chain.userId.get()).isNull();
    }

    @Test
    void guestCannotWriteNote() {
        RecordingChain chain = new RecordingChain();
        ServerWebExchange ex = exchange(HttpMethod.POST, "/note");

        filter.filter(ex, chain).block();

        assertThat(chain.invoked).isFalse();
        assertThat(ex.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void guestCannotDownloadFile() {
        RecordingChain chain = new RecordingChain();
        ServerWebExchange ex = exchange(HttpMethod.GET, "/file/download/abc.zip");

        filter.filter(ex, chain).block();

        assertThat(chain.invoked).isFalse();
        assertThat(ex.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void loggedInUserCanSendMessage() {
        String token = JwtUtil.createToken(42L);
        when(valueOps.get("login:token:42")).thenReturn(Mono.just(token));
        RecordingChain chain = new RecordingChain();
        ServerWebExchange ex = MockServerWebExchange.from(
                MockServerHttpRequest.post("/message").header(TOKEN_HEADER, token).build());

        filter.filter(ex, chain).block();

        assertThat(chain.invoked).isTrue();
        assertThat(chain.userId.get()).isEqualTo("42");
    }

    @Test
    void loggedInNonOwnerCannotWriteNote() {
        String token = JwtUtil.createToken(42L);
        when(valueOps.get("login:token:42")).thenReturn(Mono.just(token));
        RecordingChain chain = new RecordingChain();
        ServerWebExchange ex = MockServerWebExchange.from(
                MockServerHttpRequest.post("/note").header(TOKEN_HEADER, token).build());

        filter.filter(ex, chain).block();

        assertThat(chain.invoked).isFalse();
        assertThat(ex.getResponse().getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void ownerCanWriteNote() {
        String token = JwtUtil.createToken(1L);
        when(valueOps.get("login:token:1")).thenReturn(Mono.just(token));
        RecordingChain chain = new RecordingChain();
        ServerWebExchange ex = MockServerWebExchange.from(
                MockServerHttpRequest.post("/note").header(TOKEN_HEADER, token).build());

        filter.filter(ex, chain).block();

        assertThat(chain.invoked).isTrue();
        assertThat(chain.userId.get()).isEqualTo("1");
    }

    @Test
    void searchAdminRequiresLogin() {
        RecordingChain chain = new RecordingChain();
        ServerWebExchange ex = exchange(HttpMethod.GET, "/search/admin/dlq");

        filter.filter(ex, chain).block();

        assertThat(chain.invoked).isFalse();
        assertThat(ex.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void guestCannotSpoofUserId() {
        RecordingChain chain = new RecordingChain();
        ServerWebExchange ex = MockServerWebExchange.from(
                MockServerHttpRequest.get("/note").header(USER_ID_HEADER, "1").build());

        filter.filter(ex, chain).block();

        assertThat(chain.invoked).isTrue();
        assertThat(chain.userId.get()).as("客户端伪造的 X-User-Id 必须被移除").isNull();
    }
}
