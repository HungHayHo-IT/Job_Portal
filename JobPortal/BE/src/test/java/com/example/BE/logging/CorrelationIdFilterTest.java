package com.example.BE.logging;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.PatternLayout;
import ch.qos.logback.classic.spi.LoggingEvent;
import com.example.BE.cache.CaffeineCacheConfig;
import com.example.BE.repository.OutboxEventRepository;
import com.example.BE.security.JobPortalSecurityConfig;
import com.example.BE.security.TestJwtHelper;
import com.example.BE.system.SystemStatusController;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.io.InputStream;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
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
class CorrelationIdFilterTest {

    @DynamicPropertySource
    static void registerJwtSecret(DynamicPropertyRegistry registry) {
        registry.add("JWT_SECRET", TestJwtHelper::testSigningKey);
    }

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private AuthenticationProvider authenticationProvider;

    @MockBean
    private OutboxEventRepository outboxEventRepository;

    @Test
    void filterGeneratesUuidPopulatesMdcAndCleansUpEvenOnException() throws Exception {
        CorrelationIdFilter filter = new CorrelationIdFilter();
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/system/status/public");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<String> observedMdc = new AtomicReference<>();

        filter.doFilter(request, response, (req, res) -> observedMdc.set(MDC.get("requestId")));

        String headerId = response.getHeader(CorrelationIdFilter.REQUEST_ID_HEADER);
        assertNotNull(headerId);
        assertEquals(headerId, observedMdc.get());
        assertDoesNotThrow(() -> UUID.fromString(headerId));
        assertNull(MDC.get("requestId"));

        MockHttpServletResponse errorResponse = new MockHttpServletResponse();
        assertThrows(ServletException.class, () -> filter.doFilter(request, errorResponse, (req, res) -> {
            throw new ServletException("boom");
        }));
        assertNotNull(errorResponse.getHeader(CorrelationIdFilter.REQUEST_ID_HEADER));
        assertNull(MDC.get("requestId"));
    }

    @Test
    void filterPreservesValidHeaderAndRejectsUnsafeOrOverlongHeader() throws Exception {
        CorrelationIdFilter filter = new CorrelationIdFilter();

        MockHttpServletRequest validReq = new MockHttpServletRequest("GET", "/api/v1/jobs/public");
        validReq.addHeader(CorrelationIdFilter.REQUEST_ID_HEADER, "req-123_abc.45");
        MockHttpServletResponse validRes = new MockHttpServletResponse();
        filter.doFilter(validReq, validRes, (req, res) -> {
        });
        assertEquals("req-123_abc.45", validRes.getHeader(CorrelationIdFilter.REQUEST_ID_HEADER));

        List<String> invalidHeaders = List.of("bad\r\ninjected", "bad\"quote", "   ", "a".repeat(65));
        for (String invalid : invalidHeaders) {
            MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/v1/jobs/public");
            req.addHeader(CorrelationIdFilter.REQUEST_ID_HEADER, invalid);
            MockHttpServletResponse res = new MockHttpServletResponse();
            filter.doFilter(req, res, (servletReq, servletRes) -> {
            });
            String generated = res.getHeader(CorrelationIdFilter.REQUEST_ID_HEADER);
            assertNotNull(generated);
            assertNotEquals(invalid, generated);
            assertDoesNotThrow(() -> UUID.fromString(generated));
        }
    }

    @Test
    void securityChainResponsesIncludeRequestIdHeaderOnPublicAndUnauthorizedRoutes() throws Exception {
        when(outboxEventRepository.countGroupedByStatus()).thenReturn(List.of());

        MvcResult publicResult = mockMvc.perform(get("/api/v1/system/status/public"))
                .andExpect(status().isOk())
                .andExpect(header().exists(CorrelationIdFilter.REQUEST_ID_HEADER))
                .andReturn();
        String generated = publicResult.getResponse().getHeader(CorrelationIdFilter.REQUEST_ID_HEADER);
        assertDoesNotThrow(() -> UUID.fromString(generated));

        mockMvc.perform(get("/api/v1/system/status/public")
                .header(CorrelationIdFilter.REQUEST_ID_HEADER, "trace-demo-01"))
                .andExpect(status().isOk())
                .andExpect(header().string(CorrelationIdFilter.REQUEST_ID_HEADER, "trace-demo-01"));

        MvcResult unauthResult = mockMvc.perform(get("/api/v1/companies/admin"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().exists(CorrelationIdFilter.REQUEST_ID_HEADER))
                .andReturn();
        assertDoesNotThrow(() -> UUID.fromString(
                unauthResult.getResponse().getHeader(CorrelationIdFilter.REQUEST_ID_HEADER)));
    }

    @Test
    void prodProfileConfigDisablesSqlAndOtlpAndRendersValidJsonLogWithRequestId() throws Exception {
        Properties props = new Properties();
        try (InputStream is = new ClassPathResource("application-prod.properties").getInputStream()) {
            props.load(is);
        }

        assertEquals("false", props.getProperty("spring.jpa.show-sql"));
        assertTrue(props.getProperty("spring.datasource.hikari.maximum-pool-size").contains("5"));
        assertTrue(props.getProperty("management.otlp.metrics.export.enabled").contains("false"));
        assertTrue(props.getProperty("management.tracing.enabled").contains("false"));
        assertEquals("WARN", props.getProperty("logging.level.com.example.BE.aspects.LoggingAndPerformanceAspect"));

        LoggerContext context = new LoggerContext();
        PatternLayout layout = new PatternLayout();
        layout.setContext(context);
        layout.setPattern(props.getProperty("logging.pattern.console"));
        layout.start();
        try {
            Logger logger = context.getLogger("com.example.BE.logging.CorrelationIdFilter");
            LoggingEvent event = new LoggingEvent(
                    Logger.FQCN,
                    logger,
                    Level.INFO,
                    "HTTP GET /api/v1/jobs \"quoted\" \\ \t line2\nnext",
                    null,
                    null);
            // LoggerContext cô lập không có MDCAdapter mặc định nên gán map trực tiếp lên LoggingEvent.
            event.setMDCPropertyMap(Map.of("requestId", "req-prod-01"));
            String rendered = layout.doLayout(event).replaceAll("\\R$", "");
            assertFalse(rendered.contains("\n"));
            assertFalse(rendered.contains("\r"));
            assertFalse(rendered.contains("\t"));

            JsonNode node = new ObjectMapper().readTree(rendered);
            assertEquals("req-prod-01", node.get("requestId").asText());
            assertEquals("INFO", node.get("level").asText());
            assertTrue(node.get("message").asText().contains("HTTP GET /api/v1/jobs"));

            // Đảm bảo %ex{1} có tab/newline trong stack trace vẫn tạo JSON hợp lệ 1 dòng theo RFC 8259.
            LoggingEvent errorEvent = new LoggingEvent(
                    Logger.FQCN,
                    logger,
                    Level.ERROR,
                    "Unhandled error",
                    new RuntimeException("boom\t\"quoted\"\nline2"),
                    null);
            errorEvent.setMDCPropertyMap(Map.of("requestId", "req-prod-err"));
            String errorRendered = layout.doLayout(errorEvent).replaceAll("\\R$", "");
            assertFalse(errorRendered.contains("\n"));
            assertFalse(errorRendered.contains("\r"));
            assertFalse(errorRendered.contains("\t"));

            JsonNode errorNode = new ObjectMapper().readTree(errorRendered);
            assertEquals("req-prod-err", errorNode.get("requestId").asText());
            assertEquals("ERROR", errorNode.get("level").asText());
            assertTrue(errorNode.get("error").asText().contains("RuntimeException"));
        } finally {
            layout.stop();
            context.stop();
        }
    }
}
