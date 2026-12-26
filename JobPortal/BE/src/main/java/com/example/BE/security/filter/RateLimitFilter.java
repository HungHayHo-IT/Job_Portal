package com.example.BE.security.filter;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.ConsumptionProbe;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

// Không gắn @Component để tránh Spring Boot đăng ký trùng vào Servlet filter chain ngoài SecurityFilterChain.
public class RateLimitFilter extends OncePerRequestFilter {

    private static final String HEADER_REMAINING = "X-Rate-Limit-Remaining";
    private static final String HEADER_RETRY_AFTER = "Retry-After";
    private static final String AUTH_PATH_PREFIX = "/api/v1/auth/";
    private static final String AUTH_PATH_EXACT = "/api/v1/auth";
    private static final String APPLY_PATH = "/api/v1/users/job-applications/jobseeker";
    private static final String STATUS_UPDATE_PATH = "/api/v1/jobs/applications/employer";

    private final boolean enabled;
    private final int authRpm;
    private final int applyRpm;
    private final int statusUpdateRpm;
    // Dùng Caffeine có giới hạn kích thước và TTL để tránh rò bộ nhớ khi bị quét từ nhiều IP trên gói 512MB RAM.
    private final Cache<String, Bucket> buckets;

    public RateLimitFilter(Environment environment) {
        this(
                readBoolean(environment, "rate-limit.enabled", true),
                readInt(environment, "rate-limit.auth.requests-per-minute", 10),
                readInt(environment, "rate-limit.apply.requests-per-minute", 5),
                readInt(environment, "rate-limit.status-update.requests-per-minute", 5),
                readLong(environment, "rate-limit.cache.max-size", 10_000L),
                readLong(environment, "rate-limit.cache.expire-minutes", 10L)
        );
    }

    public RateLimitFilter(
            boolean enabled,
            int authRpm,
            int applyRpm,
            int statusUpdateRpm,
            long maxCacheSize,
            long cacheExpireMinutes
    ) {
        this.enabled = enabled;
        this.authRpm = Math.max(1, authRpm);
        this.applyRpm = Math.max(1, applyRpm);
        this.statusUpdateRpm = Math.max(1, statusUpdateRpm);
        this.buckets = Caffeine.newBuilder()
                .maximumSize(Math.max(1L, maxCacheSize))
                .expireAfterAccess(Duration.ofMinutes(Math.max(1L, cacheExpireMinutes)))
                .build();
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        if (!enabled || "OPTIONS".equalsIgnoreCase(request.getMethod())) {
            filterChain.doFilter(request, response);
            return;
        }

        RateLimitRule rule = matchRule(request);
        if (rule == null) {
            filterChain.doFilter(request, response);
            return;
        }

        Bucket bucket = buckets.get(rule.bucketKey(), ignored -> createBucket(rule.requestsPerMinute()));
        ConsumptionProbe probe = bucket.tryConsumeAndReturnRemaining(1);
        if (probe.isConsumed()) {
            response.setHeader(HEADER_REMAINING, String.valueOf(probe.getRemainingTokens()));
            filterChain.doFilter(request, response);
            return;
        }

        long retryAfterSeconds = Math.max(1L, (probe.getNanosToWaitForRefill() + 999_999_999L) / 1_000_000_000L);
        writeTooManyRequests(response, retryAfterSeconds);
    }

    private RateLimitRule matchRule(HttpServletRequest request) {
        String path = request.getRequestURI();
        String method = request.getMethod();
        if (path == null || method == null) {
            return null;
        }
        if (path.startsWith(AUTH_PATH_PREFIX) || AUTH_PATH_EXACT.equals(path)) {
            return new RateLimitRule("auth:ip:" + resolveClientIp(request), authRpm);
        }
        if ("POST".equalsIgnoreCase(method) && APPLY_PATH.equals(path)) {
            return new RateLimitRule("apply:" + resolveUserOrIpKey(request), applyRpm);
        }
        if ("PATCH".equalsIgnoreCase(method) && STATUS_UPDATE_PATH.equals(path)) {
            return new RateLimitRule("status:" + resolveUserOrIpKey(request), statusUpdateRpm);
        }
        return null;
    }

    // Dựa vào remoteAddr vì server.forward-headers-strategy=framework đã xử lý proxy header an toàn, tránh giả mạo X-Forwarded-For thô.
    private String resolveClientIp(HttpServletRequest request) {
        String remoteAddr = request.getRemoteAddr();
        return (remoteAddr == null || remoteAddr.isBlank()) ? "unknown" : remoteAddr.trim();
    }

    private String resolveUserOrIpKey(HttpServletRequest request) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null
                && authentication.isAuthenticated()
                && !(authentication instanceof AnonymousAuthenticationToken)
                && authentication.getName() != null
                && !authentication.getName().isBlank()) {
            return "user:" + authentication.getName().trim().toLowerCase();
        }
        return "ip:" + resolveClientIp(request);
    }

    private Bucket createBucket(int requestsPerMinute) {
        return Bucket.builder()
                .addLimit(limit -> limit.capacity(requestsPerMinute)
                        .refillGreedy(requestsPerMinute, Duration.ofMinutes(1)))
                .build();
    }

    private void writeTooManyRequests(HttpServletResponse response, long retryAfterSeconds) throws IOException {
        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        response.setHeader(HEADER_REMAINING, "0");
        response.setHeader(HEADER_RETRY_AFTER, String.valueOf(retryAfterSeconds));
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        String message = "Too many requests. Please try again later.";
        String body = "{\"type\":\"urn:jobportal:error:rate-limit-exceeded\","
                + "\"title\":\"Too Many Requests\","
                + "\"status\":429,"
                + "\"detail\":\"" + message + "\","
                + "\"message\":\"" + message + "\","
                + "\"retryAfterSeconds\":" + retryAfterSeconds + "}";
        response.getWriter().write(body);
    }

    public long estimatedCacheSize() {
        return buckets.estimatedSize();
    }

    public void cleanUpCache() {
        buckets.cleanUp();
    }

    private static boolean readBoolean(Environment env, String key, boolean fallback) {
        return env != null ? env.getProperty(key, Boolean.class, fallback) : fallback;
    }

    private static int readInt(Environment env, String key, int fallback) {
        return env != null ? env.getProperty(key, Integer.class, fallback) : fallback;
    }

    private static long readLong(Environment env, String key, long fallback) {
        return env != null ? env.getProperty(key, Long.class, fallback) : fallback;
    }

    private record RateLimitRule(String bucketKey, int requestsPerMinute) {
    }
}
