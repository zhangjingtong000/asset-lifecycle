package com.yuanhang.asset.security;

import com.yuanhang.asset.common.ErrorCode;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * E5 / G4 接口限流：轻量内存滑动窗口（无需引入 Redis / 网关）。
 *
 * <p>两个维度分别计数：
 * <ul>
 *   <li>登录接口（POST /auth/login）：{@code app.security.rate.login-per-minute} 次/分钟/IP</li>
 *   <li>写接口（POST/PUT/DELETE，排除登录与健康检查）：{@code app.security.rate.write-per-minute} 次/分钟/IP</li>
 * </ul>
 * 超限返回 HTTP 429 + Result 结构 body（业务码 {@link ErrorCode#RATE_LIMITED}）。
 * 默认阈值偏宽松，正常交互与自动化回归不会触发；生产可按压测结论收紧。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 2)
public class RateLimitFilter extends OncePerRequestFilter {

    @Value("${app.security.rate.enabled:true}")
    private boolean enabled;

    @Value("${app.security.rate.login-per-minute:120}")
    private int loginPerMinute;

    @Value("${app.security.rate.write-per-minute:1200}")
    private int writePerMinute;

    private static final long WINDOW_MS = 60_000L;

    private final Map<String, Deque<Long>> counters = new ConcurrentHashMap<>();

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        if (!enabled) {
            filterChain.doFilter(request, response);
            return;
        }
        String path = request.getRequestURI();
        String method = request.getMethod();
        if (isHealth(path)) {
            filterChain.doFilter(request, response);
            return;
        }
        int limit = limitFor(path, method);
        if (limit > 0) {
            String key = bucket(path, method) + "|" + ClientIp.of(request);
            if (!allow(key, limit)) {
                response.setStatus(429);
                response.setContentType("application/json;charset=UTF-8");
                response.getWriter().write("{\"code\":" + ErrorCode.RATE_LIMITED
                        + ",\"message\":\"请求过于频繁，请稍后再试\",\"data\":null}");
                return;
            }
        }
        filterChain.doFilter(request, response);
    }

    private boolean isHealth(String path) {
        return "/health".equals(path) || path.startsWith("/actuator");
    }

    private int limitFor(String path, String method) {
        if ("/auth/login".equals(path) && "POST".equalsIgnoreCase(method)) {
            return loginPerMinute;
        }
        if ("POST".equalsIgnoreCase(method) || "PUT".equalsIgnoreCase(method) || "DELETE".equalsIgnoreCase(method)) {
            return writePerMinute;
        }
        return 0;
    }

    private String bucket(String path, String method) {
        return "/auth/login".equals(path) && "POST".equalsIgnoreCase(method)
                ? "login" : "write-" + method.toUpperCase();
    }

    private boolean allow(String key, int limit) {
        long now = System.currentTimeMillis();
        Deque<Long> window = counters.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (window) {
            while (!window.isEmpty() && now - window.peekFirst() > WINDOW_MS) {
                window.pollFirst();
            }
            if (window.size() >= limit) {
                return false;
            }
            window.addLast(now);
            return true;
        }
    }
}
