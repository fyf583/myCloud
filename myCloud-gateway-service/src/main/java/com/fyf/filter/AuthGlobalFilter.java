package com.fyf.filter;

import com.fyf.constant.RedisKeys;
import com.fyf.util.JwtUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * 网关统一鉴权，分三步：
 * <ol>
 *   <li>校验 token 的 JWT 签名与有效期；</li>
 *   <li>校验 Redis 里的会话：{@code login:token:{userId}} 必须与请求 token 完全一致。
 *       退出登录会删除该 key，重新登录会覆盖成新 token，因此旧 token 会立即失效；</li>
 *   <li>解析出 userId 后以 {@code X-User-Id} 透传给下游服务。</li>
 * </ol>
 * 注意：先删掉客户端自带的 {@code X-User-Id} 再写入网关解析出的值，防止伪造用户身份。
 */
@Component
public class AuthGlobalFilter implements GlobalFilter, Ordered {

    private static final Logger log = LoggerFactory.getLogger(AuthGlobalFilter.class);

    private static final String HEADER_TOKEN = "token";
    private static final String HEADER_USER_ID = "X-User-Id";

    private static final String MSG_NOT_LOGIN = "未登录";
    private static final String MSG_TOKEN_INVALID = "token 无效或已过期";
    private static final String MSG_SESSION_EXPIRED = "登录状态已失效，请重新登录";
    private static final String MSG_REDIS_DOWN = "鉴权服务暂不可用，请稍后重试";

    private static final List<String> EXCLUDE_PATH = List.of(
            "/auth/login",
            "/auth/register",
            "/auth/captcha",
            // 相册图片静态访问：浏览器 <img> 标签无法携带 token 请求头，
            // 因此该前缀放行（文件名是 UUID，不可枚举）
            "/album/file/",
            // 文件下载：浏览器 <a download> 无法携带 token 请求头，
            // 同样用 UUID 文件名保证不可枚举
            "/file/download/",
            // 健康检查探针：K8s / 监控系统不会带 token，只放行 health 这一个端点
            "/actuator/health"
    );

    private final ReactiveStringRedisTemplate redisTemplate;

    public AuthGlobalFilter(ReactiveStringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String path = exchange.getRequest().getURI().getPath();

        // 放行浏览器的跨域预检请求（OPTIONS），预检请求不会携带 token
        if (HttpMethod.OPTIONS.equals(exchange.getRequest().getMethod())) {
            return chain.filter(exchange);
        }

        // 放行白名单
        if (EXCLUDE_PATH.stream().anyMatch(path::startsWith)) {
            return chain.filter(exchange);
        }

        String token = exchange.getRequest().getHeaders().getFirst(HEADER_TOKEN);
        if (token == null || token.isEmpty()) {
            return writeResponse(exchange, HttpStatus.UNAUTHORIZED, 401, MSG_NOT_LOGIN);
        }

        Long userId;
        try {
            userId = JwtUtil.getUserIdFromToken(token);
        } catch (Exception e) {
            return writeResponse(exchange, HttpStatus.UNAUTHORIZED, 401, MSG_TOKEN_INVALID);
        }

        // 再核对 Redis 会话：登出 / 换设备重新登录后，旧 token 立刻失效
        String sessionKey = RedisKeys.LOGIN_TOKEN_PREFIX + userId;
        return redisTemplate.opsForValue()
                .get(sessionKey)
                .onErrorResume(e -> {
                    log.error("读取 Redis 登录会话失败，key={}", sessionKey, e);
                    return Mono.error(new SessionCheckException());
                })
                .doOnNext(savedToken -> log.debug("会话校验 key={} 请求token长度={} Redis值长度={} 一致={}",
                        sessionKey, token.length(), savedToken.length(), token.equals(savedToken)))
                // 注意：这里必须用 defaultIfEmpty("") 把「key 不存在」变成一个可判定的字符串。
                // 不能写成 ...flatMap(...).switchIfEmpty(...)：因为 flatMap 返回的是 chain.filter(...) 的
                // Mono<Void>，它只 complete 不 emit，会被 switchIfEmpty 一律当成「空」而误判会话失效。
                .defaultIfEmpty("")
                .flatMap(savedToken -> !savedToken.isEmpty() && token.equals(savedToken)
                        ? chain.filter(exchange.mutate().request(forwardRequest(exchange, userId)).build())
                        : writeResponse(exchange, HttpStatus.UNAUTHORIZED, 401, MSG_SESSION_EXPIRED))
                .onErrorResume(SessionCheckException.class,
                        e -> writeResponse(exchange, HttpStatus.SERVICE_UNAVAILABLE, 503, MSG_REDIS_DOWN));
    }

    /** 用网关解析出的 userId 覆盖请求头里的 X-User-Id，防止客户端伪造 */
    private ServerHttpRequest forwardRequest(ServerWebExchange exchange, Long userId) {
        return exchange.getRequest().mutate()
                .headers(headers -> {
                    headers.remove(HEADER_USER_ID);
                    headers.set(HEADER_USER_ID, String.valueOf(userId));
                })
                .build();
    }

    private Mono<Void> writeResponse(ServerWebExchange exchange, HttpStatus status, int code, String msg) {
        exchange.getResponse().setStatusCode(status);
        exchange.getResponse().getHeaders().add("Content-Type", "application/json;charset=UTF-8");
        String body = "{\"code\":" + code + ",\"msg\":\"" + msg + "\"}";
        DataBuffer buffer = exchange.getResponse().bufferFactory()
                .wrap(body.getBytes(StandardCharsets.UTF_8));
        return exchange.getResponse().writeWith(Mono.just(buffer));
    }

    @Override
    public int getOrder() {
        return 0;
    }

    /** 仅用于区分「Redis 读会话失败」，避免把下游业务异常也误报成 503 */
    private static class SessionCheckException extends RuntimeException {
    }
}

