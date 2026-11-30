package com.fyf.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * 相册静态图片响应头加固（只作用于 /album/file/**，该前缀在网关白名单里、没有 token）：
 * <ul>
 *   <li>{@code X-Content-Type-Options: nosniff}：禁止浏览器把伪装文件嗅探成 HTML/JS 执行</li>
 *   <li>{@code Content-Security-Policy: default-src 'none'; sandbox}：即使被直接打开也不能跑脚本</li>
 *   <li>固定缓存，减少 <img> 重复请求</li>
 * </ul>
 * 上传侧另有魔数校验，这里再兜一层，避免历史文件或未来改动留下口子。
 */
@Component
public class AlbumStaticResourceFilter extends OncePerRequestFilter implements Ordered {

    private static final String PREFIX = "/album/file/";

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith(PREFIX);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        response.setHeader("X-Content-Type-Options", "nosniff");
        response.setHeader("Content-Security-Policy", "default-src 'none'; img-src 'self'; sandbox");
        response.setHeader("Cache-Control", "public, max-age=86400");
        filterChain.doFilter(request, response);
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }
}
