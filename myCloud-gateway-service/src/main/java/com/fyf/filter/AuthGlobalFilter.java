package com.fyf.filter;

import com.fyf.constant.RedisKeys;
import com.fyf.util.JwtUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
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
 * 网关统一鉴权（三级权限），在 JWT + Redis 会话校验的基础上按路径分级：
 * <pre>
 * 角色      能做
 * ---------------------------------------------------------------
 * 游客      所有查看类 GET（留言/笔记/日记/相册/文件/歌单/日程/搜索）
 *           以及 /album/file/**（&lt;img&gt; 带不了 token）
 * 登录用户  + GET /user/**、GET /file/download/**（下载）、POST /message（发留言）
 * 站长      + 其余所有写操作、/search/admin/**、封号接口
 * </pre>
 * 校验顺序：
 * <ol>
 *   <li>校验 token 的 JWT 签名与有效期；</li>
 *   <li>校验 Redis 会话 {@code login:token:{userId}}：登出 / 换设备 / 封号后旧 token 立即失效；</li>
 *   <li>按 {@link Access} 判断是否满足；通过后把 userId 以 {@code X-User-Id} 透传给下游。</li>
 * </ol>
 * 注意：任何放行都会先删掉客户端自带的 {@code X-User-Id}，只有 token 校验通过才写入真实值，防止伪造。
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
    private static final String MSG_NOT_OWNER = "仅站长可操作";

    /** 请求需要的身份等级 */
    private enum Access {
        /** 游客可访问（查看类 GET、图片） */
        PUBLIC,
        /** 任意登录用户（个人资料、下载、发留言、登出） */
        LOGIN,
        /** 仅站长（写操作、搜索运维接口） */
        OWNER
    }

    /** 完全公开：登录 / 注册 / 验证码（无需 token） */
    private static final List<String> PUBLIC_EXACT = List.of(
            "/auth/login",
            "/auth/register",
            "/auth/captcha"
    );

    /** 站长用户 id：默认 1，可用环境变量 MYCLOUD_OWNER_USER_ID 覆盖 */
    private final Long ownerUserId;

    private final ReactiveStringRedisTemplate redisTemplate;

    public AuthGlobalFilter(ReactiveStringRedisTemplate redisTemplate,
                            @Value("${mycloud.owner-user-id:1}") Long ownerUserId) {
        this.redisTemplate = redisTemplate;
        this.ownerUserId = ownerUserId;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        ServerHttpRequest request = exchange.getRequest();
        String path = request.getURI().getPath();

        // 跨域预检不带 token，也不能携带身份头
        if (HttpMethod.OPTIONS.equals(request.getMethod())) {
            return chain.filter(withIdentity(exchange, null));
        }

        Access access = resolveAccess(path, request.getMethod());
        String token = request.getHeaders().getFirst(HEADER_TOKEN);

        // 没带 token：游客可读的路径放行；需要登录的路径 401
        if (token == null || token.isEmpty()) {
            return access == Access.PUBLIC
                    ? chain.filter(withIdentity(exchange, null))
                    : writeResponse(exchange, HttpStatus.UNAUTHORIZED, 401, MSG_NOT_LOGIN);
        }

        Long userId;
        try {
            userId = JwtUtil.getUserIdFromToken(token);
        } catch (Exception e) {
            // 带了失效 token 的游客仍可浏览公开内容；写操作/个人接口才拒绝
            return access == Access.PUBLIC
                    ? chain.filter(withIdentity(exchange, null))
                    : writeResponse(exchange, HttpStatus.UNAUTHORIZED, 401, MSG_TOKEN_INVALID);
        }
        if (userId == null) {
            return access == Access.PUBLIC
                    ? chain.filter(withIdentity(exchange, null))
                    : writeResponse(exchange, HttpStatus.UNAUTHORIZED, 401, MSG_TOKEN_INVALID);
        }

        Long currentUserId = userId;
        // 再核对 Redis 会话：登出 / 换设备重新登录 / 被封号后，旧 token 立刻失效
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
                .flatMap(savedToken -> {
                    boolean sessionOk = !savedToken.isEmpty() && token.equals(savedToken);
                    if (!sessionOk) {
                        // 会话失效的游客：公开内容仍可看（按游客处理），其它拒绝
                        return access == Access.PUBLIC
                                ? chain.filter(withIdentity(exchange, null))
                                : writeResponse(exchange, HttpStatus.UNAUTHORIZED, 401, MSG_SESSION_EXPIRED);
                    }
                    // 写操作 / 运维接口只给站长
                    if (access == Access.OWNER && !ownerUserId.equals(currentUserId)) {
                        return writeResponse(exchange, HttpStatus.FORBIDDEN, 403, MSG_NOT_OWNER);
                    }
                    return chain.filter(withIdentity(exchange, currentUserId));
                })
                .onErrorResume(SessionCheckException.class,
                        e -> writeResponse(exchange, HttpStatus.SERVICE_UNAVAILABLE, 503, MSG_REDIS_DOWN));
    }

    /**
     * 计算某个请求需要什么身份：
     * <ul>
     *   <li>{@link Access#PUBLIC}：游客可访问（所有查看类 GET + 图片）</li>
     *   <li>{@link Access#LOGIN}：任意登录用户（个人资料、下载、发留言、登出）</li>
     *   <li>{@link Access#OWNER}：仅站长（其余写操作、搜索运维接口）</li>
     * </ul>
     */
    private Access resolveAccess(String path, HttpMethod method) {
        if (PUBLIC_EXACT.contains(path)) {
            return Access.PUBLIC;
        }
        // 登出必须登录（/auth/ 下除上面三个之外的接口）
        if (path.startsWith("/auth/")) {
            return Access.LOGIN;
        }
        // 相册图片：<img> 无法携带 token，且属于「查看」
        if (path.startsWith("/album/file/")) {
            return Access.PUBLIC;
        }

        boolean readOnly = HttpMethod.GET.equals(method) || HttpMethod.HEAD.equals(method);
        if (readOnly) {
            // 首页资料卡固定显示站长资料，游客也能拿（公开接口）
            if ("/user/owner".equals(path)) {
                return Access.PUBLIC;
            }
            if (path.startsWith("/user/")) {
                return Access.LOGIN;        // 个人资料
            }
            if (path.startsWith("/file/download/")) {
                return Access.LOGIN;        // 文件下载：登录用户可用
            }
            if (path.startsWith("/search/admin")) {
                return Access.OWNER;        // 回填 / 死信等运维接口
            }
            return Access.PUBLIC;           // 其余 GET：游客可看
        }

        // 非 GET：只有「发留言」登录即可，其余都是站长操作
        if ("/message".equals(path)) {
            return Access.LOGIN;
        }
        return Access.OWNER;
    }

    /** 转发前先删掉客户端伪造的 X-User-Id；只有 token 校验通过才写入真实 userId */
    private ServerWebExchange withIdentity(ServerWebExchange exchange, Long userId) {
        ServerHttpRequest mutated = exchange.getRequest().mutate()
                .headers(headers -> {
                    headers.remove(HEADER_USER_ID);
                    if (userId != null) {
                        headers.set(HEADER_USER_ID, String.valueOf(userId));
                    }
                })
                .build();
        return exchange.mutate().request(mutated).build();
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

