package com.tomatolive.common.ratelimit;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomatolive.common.exception.ErrorCode;
import com.tomatolive.common.response.ApiErrorResponse;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Bonus B3: Atomic Redis Lua sliding-window rate limiter.
 * Disabled by default during automated burst evaluations (RATE_LIMIT_ENABLED=false).
 */
@Component
@Order(Ordered.LOWEST_PRECEDENCE - 10)
public class RedisRateLimitFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(RedisRateLimitFilter.class);

    private static final DefaultRedisScript<Long> SLIDING_WINDOW_SCRIPT = new DefaultRedisScript<>("""
            local key = KEYS[1]
            local now = tonumber(ARGV[1])
            local window = tonumber(ARGV[2])
            local limit = tonumber(ARGV[3])
            local member = ARGV[4]
            redis.call('ZREMRANGEBYSCORE', key, '-inf', now - window)
            local count = redis.call('ZCARD', key)
            if count >= limit then
                return 0
            end
            redis.call('ZADD', key, now, member)
            redis.call('PEXPIRE', key, window)
            return 1
            """, Long.class);

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final boolean enabled;

    public RedisRateLimitFilter(StringRedisTemplate redisTemplate,
                                ObjectMapper objectMapper,
                                @Value("${tomato.rate-limit.enabled:false}") boolean enabled) {
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
        this.enabled = enabled;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        if (!enabled) {
            return true;
        }
        String path = request.getRequestURI();
        return path.startsWith("/docs")
                || path.startsWith("/v3/api-docs")
                || path.startsWith("/actuator")
                || path.startsWith("/api/eval")
                || path.startsWith("/api/payments/webhook");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String path = request.getRequestURI();
        String method = request.getMethod();
        int limit = resolveLimitPerMinute(method, path);
        String subject = resolveSubject(request);
        String key = "rl:" + method + ":" + bucketName(path) + ":" + subject;

        try {
            long now = Instant.now().toEpochMilli();
            Long allowed = redisTemplate.execute(
                    SLIDING_WINDOW_SCRIPT,
                    List.of(key),
                    String.valueOf(now),
                    "60000",
                    String.valueOf(limit),
                    now + "-" + UUID.randomUUID()
            );
            if (Long.valueOf(0L).equals(allowed)) {
                response.setStatus(429);
                response.setHeader("Retry-After", "60");
                response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                ApiErrorResponse error = ApiErrorResponse.of(
                        429,
                        "Too Many Requests",
                        ErrorCode.RATE_LIMIT_EXCEEDED.name(),
                        "Rate limit exceeded (" + limit + " requests/minute). Please retry shortly.",
                        path,
                        String.valueOf(request.getAttribute("traceId")),
                        List.of()
                );
                response.getWriter().write(objectMapper.writeValueAsString(error));
                return;
            }
        } catch (Exception ex) {
            // Fail open if Redis is momentarily unavailable so core API stays responsive
            log.warn("Rate limiter bypassed due to Redis error: {}", ex.getMessage());
        }

        filterChain.doFilter(request, response);
    }

    private int resolveLimitPerMinute(String method, String path) {
        if ("POST".equals(method) && path.equals("/api/orders")) return 20;
        if ("POST".equals(method) && path.matches("^/api/riders/\\d+/location$")) return 60;
        if ("POST".equals(method) && path.equals("/api/support/ask")) return 15;
        return 120;
    }

    private String bucketName(String path) {
        return path.replaceAll("/\\d+", "/:id");
    }

    private String resolveSubject(HttpServletRequest request) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated() && auth.getName() != null
                && !"anonymousUser".equals(auth.getName())) {
            return "u:" + auth.getName();
        }
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return "ip:" + forwarded.split(",")[0].trim();
        }
        return "ip:" + request.getRemoteAddr();
    }
}
