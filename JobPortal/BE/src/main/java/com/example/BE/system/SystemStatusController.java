package com.example.BE.system;

import com.example.BE.entity.OutboxEvent;
import com.example.BE.repository.OutboxEventRepository;
import com.github.benmanes.caffeine.cache.stats.CacheStats;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.caffeine.CaffeineCache;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

@Slf4j
@RestController
@RequestMapping("/api/v1/system")
@RequiredArgsConstructor
public class SystemStatusController {

    private static final List<String> TRACKED_CACHES = List.of("jobs", "companies", "public-companies", "roles");

    private final CacheManager cacheManager;
    private final OutboxEventRepository outboxEventRepository;

    // Trả luôn HTTP 200 với no-store để FE vẫn hiển thị chỉ số Caffeine cache kèm nhãn DOWN khi DB gặp sự cố.
    @GetMapping("/status/public")
    public ResponseEntity<SystemStatusResponse> getPublicStatus() {
        DbProbeResult dbProbe = probeDatabaseAndOutbox();
        String overallStatus = dbProbe.up() ? "UP" : "DOWN";
        DatabaseStatus database = new DatabaseStatus(overallStatus, dbProbe.responseTimeMs());
        List<CacheStatus> caches = readCacheStatuses();

        SystemStatusResponse body = new SystemStatusResponse(
                overallStatus,
                database,
                caches,
                dbProbe.outbox(),
                Instant.now());
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(body);
    }

    private DbProbeResult probeDatabaseAndOutbox() {
        long startNanos = System.nanoTime();
        try {
            OutboxSummary summary = readOutboxSummary();
            long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
            return new DbProbeResult(true, elapsedMs, summary);
        } catch (RuntimeException ex) {
            long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
            // Chỉ ghi tên lớp ngoại lệ để không lộ URL DB, mật khẩu hay stack trace.
            log.warn("Kiem tra trang thai DB that bai: {}", ex.getClass().getSimpleName());
            return new DbProbeResult(false, elapsedMs, null);
        }
    }

    private OutboxSummary readOutboxSummary() {
        Map<OutboxEvent.Status, Long> counts = new EnumMap<>(OutboxEvent.Status.class);
        List<Object[]> rows = outboxEventRepository.countGroupedByStatus();
        for (Object[] row : rows) {
            if (row[0] instanceof OutboxEvent.Status status && row[1] instanceof Number count) {
                counts.put(status, count.longValue());
            }
        }
        long pending = counts.getOrDefault(OutboxEvent.Status.PENDING, 0L);
        long processing = counts.getOrDefault(OutboxEvent.Status.PROCESSING, 0L);
        long sent = counts.getOrDefault(OutboxEvent.Status.SENT, 0L);
        long failed = counts.getOrDefault(OutboxEvent.Status.FAILED, 0L);
        long total = pending + processing + sent + failed;
        return new OutboxSummary(pending, processing, sent, failed, total);
    }

    private List<CacheStatus> readCacheStatuses() {
        return TRACKED_CACHES.stream()
                .map(this::toCacheStatus)
                .toList();
    }

    private CacheStatus toCacheStatus(String cacheName) {
        Cache springCache = cacheManager.getCache(cacheName);
        if (!(springCache instanceof CaffeineCache caffeineCache)) {
            return new CacheStatus(cacheName, 0L, 0L, 0L, 0.0, 0L);
        }
        com.github.benmanes.caffeine.cache.Cache<Object, Object> nativeCache = caffeineCache.getNativeCache();
        CacheStats stats = nativeCache.stats();
        long requestCount = stats.requestCount();
        // Caffeine trả hitRate = 1.0 khi chưa có request nào nên cần chuẩn hóa về 0.0.
        double hitRate = requestCount == 0L ? 0.0 : Math.round(stats.hitRate() * 10_000.0) / 10_000.0;
        return new CacheStatus(
                cacheName,
                stats.hitCount(),
                stats.missCount(),
                requestCount,
                hitRate,
                nativeCache.estimatedSize());
    }

    private record DbProbeResult(boolean up, long responseTimeMs, OutboxSummary outbox) {
    }

    public record SystemStatusResponse(
            String status,
            DatabaseStatus database,
            List<CacheStatus> caches,
            OutboxSummary outbox,
            Instant checkedAt) {
    }

    public record DatabaseStatus(String status, long responseTimeMs) {
    }

    public record CacheStatus(
            String name,
            long hitCount,
            long missCount,
            long requestCount,
            double hitRate,
            long estimatedSize) {
    }

    public record OutboxSummary(
            long pending,
            long processing,
            long sent,
            long failed,
            long total) {
    }
}
