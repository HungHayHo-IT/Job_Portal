package com.example.BE.system;

import com.example.BE.cache.CaffeineCacheConfig;
import com.example.BE.entity.OutboxEvent;
import com.example.BE.repository.OutboxEventRepository;
import com.example.BE.security.JobPortalSecurityConfig;
import com.example.BE.security.TestJwtHelper;
import com.github.benmanes.caffeine.cache.stats.CacheStats;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.cache.CacheManager;
import org.springframework.cache.caffeine.CaffeineCache;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = SystemStatusController.class)
@Import({JobPortalSecurityConfig.class, CaffeineCacheConfig.class})
@TestPropertySource(properties = {
        "app.cors.allowed-origins=http://localhost:5173",
        "app.cors.allowed-methods=*",
        "app.cors.allowed-headers=*",
        "app.cors.allow-credentials=true",
        "app.cors.max-age=3600"
})
class SystemStatusControllerTest {

    @DynamicPropertySource
    static void registerJwtSecret(DynamicPropertyRegistry registry) {
        registry.add("JWT_SECRET", TestJwtHelper::testSigningKey);
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private CacheManager cacheManager;

    @MockBean
    private AuthenticationProvider authenticationProvider;

    @MockBean
    private OutboxEventRepository outboxEventRepository;

    @Test
    void publicStatusReturnsUpWithOutboxAndTrackedCachesEvenWithBadAuthHeader() throws Exception {
        when(outboxEventRepository.countGroupedByStatus()).thenReturn(List.of(
                new Object[]{OutboxEvent.Status.PENDING, 2L},
                new Object[]{OutboxEvent.Status.PROCESSING, 1L},
                new Object[]{OutboxEvent.Status.SENT, 5L},
                new Object[]{OutboxEvent.Status.FAILED, 1L}));

        mockMvc.perform(get("/api/v1/system/status/public"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.database.status").value("UP"))
                .andExpect(jsonPath("$.database.responseTimeMs").value(greaterThanOrEqualTo(0)))
                .andExpect(jsonPath("$.outbox.pending").value(2))
                .andExpect(jsonPath("$.outbox.processing").value(1))
                .andExpect(jsonPath("$.outbox.sent").value(5))
                .andExpect(jsonPath("$.outbox.failed").value(1))
                .andExpect(jsonPath("$.outbox.total").value(9))
                .andExpect(jsonPath("$.checkedAt").exists())
                .andExpect(jsonPath("$.caches.length()").value(4))
                .andExpect(jsonPath("$.caches[0].name").value("jobs"))
                .andExpect(jsonPath("$.caches[1].name").value("companies"))
                .andExpect(jsonPath("$.caches[2].name").value("public-companies"))
                .andExpect(jsonPath("$.caches[3].name").value("roles"));

        mockMvc.perform(get("/api/v1/system/status/public")
                .header(HttpHeaders.AUTHORIZATION, "BadHeader"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void cacheMetricsReflectRealCaffeineStatsAndNormalizeZeroRequests() throws Exception {
        when(outboxEventRepository.countGroupedByStatus()).thenReturn(List.of());
        CaffeineCache jobsCache = (CaffeineCache) cacheManager.getCache("jobs");
        assertNotNull(jobsCache);
        CacheStats baseline = jobsCache.getNativeCache().stats();

        String uniqueKey = "status-test-" + UUID.randomUUID();
        jobsCache.get(uniqueKey);
        jobsCache.put(uniqueKey, "value");
        jobsCache.get(uniqueKey);
        jobsCache.getNativeCache().cleanUp();

        long expectedHits = baseline.hitCount() + 1;
        long expectedMisses = baseline.missCount() + 1;
        long expectedRequests = baseline.requestCount() + 2;
        double expectedRate = Math.round(((double) expectedHits / expectedRequests) * 10_000.0) / 10_000.0;

        mockMvc.perform(get("/api/v1/system/status/public"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.caches[0].name").value("jobs"))
                .andExpect(jsonPath("$.caches[0].hitCount").value(expectedHits))
                .andExpect(jsonPath("$.caches[0].missCount").value(expectedMisses))
                .andExpect(jsonPath("$.caches[0].requestCount").value(expectedRequests))
                .andExpect(jsonPath("$.caches[0].hitRate").value(expectedRate))
                .andExpect(jsonPath("$.caches[0].estimatedSize").value(greaterThanOrEqualTo(1)))
                .andExpect(jsonPath("$.caches[3].name").value("roles"))
                .andExpect(jsonPath("$.caches[3].requestCount").value(0))
                .andExpect(jsonPath("$.caches[3].hitRate").value(0.0));
    }

    @Test
    void emptyOutboxReturnsZeroCountsAndUpStatus() throws Exception {
        when(outboxEventRepository.countGroupedByStatus()).thenReturn(List.of());

        mockMvc.perform(get("/api/v1/system/status/public"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.outbox.pending").value(0))
                .andExpect(jsonPath("$.outbox.processing").value(0))
                .andExpect(jsonPath("$.outbox.sent").value(0))
                .andExpect(jsonPath("$.outbox.failed").value(0))
                .andExpect(jsonPath("$.outbox.total").value(0));
    }

    @Test
    void databaseFailureReturnsDownWithoutLeakingDetailsAndKeepsCacheMetrics() throws Exception {
        when(outboxEventRepository.countGroupedByStatus())
                .thenThrow(new DataAccessResourceFailureException("jdbc:mysql://secret-host:3308/db password=secret"));

        MvcResult result = mockMvc.perform(get("/api/v1/system/status/public"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.status").value("DOWN"))
                .andExpect(jsonPath("$.database.status").value("DOWN"))
                .andExpect(jsonPath("$.outbox").value(nullValue()))
                .andExpect(jsonPath("$.caches.length()").value(4))
                .andReturn();

        String body = result.getResponse().getContentAsString();
        assertFalse(body.contains("jdbc"));
        assertFalse(body.contains("secret-host"));
        assertFalse(body.contains("password"));
    }
}
