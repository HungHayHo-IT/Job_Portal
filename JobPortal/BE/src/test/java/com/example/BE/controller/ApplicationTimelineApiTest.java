package com.example.BE.controller;

import com.example.BE.constants.ApplicationConstants;
import com.example.BE.entity.ApplicationStatusHistory;
import com.example.BE.entity.Job;
import com.example.BE.entity.JobApplication;
import com.example.BE.entity.JobPortalUser;
import com.example.BE.entity.OutboxEvent;
import com.example.BE.entity.Role;
import com.example.BE.repository.ApplicationStatusHistoryRepository;
import com.example.BE.repository.JobApplicationRepository;
import com.example.BE.repository.JobPortalUserRepository;
import com.example.BE.repository.JobRepository;
import com.example.BE.repository.OutboxEventRepository;
import com.example.BE.repository.RoleRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Integration test cho Flyway V5, repository và API xem timeline đơn ứng tuyển trên MySQL thật.
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "JWT_SECRET=test-jwt-secret-key-at-least-32-bytes-long-for-hs256")
class ApplicationTimelineApiTest {

    private static final String TEST_SECRET = "test-jwt-secret-key-at-least-32-bytes-long-for-hs256";
    private static final long ONE_HOUR_MS = 3_600_000L;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ApplicationStatusHistoryRepository statusHistoryRepository;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private JobApplicationRepository jobApplicationRepository;

    @Autowired
    private JobRepository jobRepository;

    @Autowired
    private JobPortalUserRepository userRepository;

    @Autowired
    private RoleRepository roleRepository;

    private final List<String> createdIdempotencyKeys = new ArrayList<>();
    private final List<Long> createdApplicationIds = new ArrayList<>();
    private final List<Long> createdUserIds = new ArrayList<>();

    // Dọn dữ liệu tạm theo đúng thứ tự khóa ngoại sau mỗi test để không làm bẩn dữ liệu seed.
    @AfterEach
    void cleanup() {
        for (String key : createdIdempotencyKeys) {
            jdbcTemplate.update("DELETE FROM outbox_events WHERE idempotency_key = ?", key);
        }
        createdIdempotencyKeys.clear();

        for (Long appId : createdApplicationIds) {
            jdbcTemplate.update("DELETE FROM application_status_history WHERE application_id = ?", appId);
            jdbcTemplate.update("DELETE FROM job_applications WHERE id = ?", appId);
        }
        createdApplicationIds.clear();

        for (Long userId : createdUserIds) {
            jdbcTemplate.update("DELETE FROM users WHERE id = ?", userId);
        }
        createdUserIds.clear();
    }

    // Kiểm tra V5 đã tạo đủ index, ràng buộc unique idempotency_key và truy vấn batch sự kiện đến hạn.
    @Test
    void v5MigrationCreatesTablesIndexesAndUniqueConstraint() {
        Map<String, IndexInfo> historyIndexes = readIndexes("application_status_history");
        assertIndex(historyIndexes, "idx_status_history_application_created",
                List.of("application_id", "created_at"), false);

        Map<String, IndexInfo> outboxIndexes = readIndexes("outbox_events");
        assertIndex(outboxIndexes, "idx_outbox_status_next_retry",
                List.of("status", "next_retry_at"), false);
        assertIndex(outboxIndexes, "uq_outbox_idempotency_key",
                List.of("idempotency_key"), true);

        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        String dueKey = "task10-due-" + UUID.randomUUID();
        String futureKey = "task10-future-" + UUID.randomUUID();
        createdIdempotencyKeys.add(dueKey);
        createdIdempotencyKeys.add(futureKey);

        long baselinePendingCount = outboxEventRepository.countByStatus(OutboxEvent.Status.PENDING);

        OutboxEvent dueEvent = buildOutboxEvent(dueKey, now.minusSeconds(30));
        OutboxEvent futureEvent = buildOutboxEvent(futureKey, now.plusSeconds(3600));
        outboxEventRepository.saveAndFlush(dueEvent);
        outboxEventRepository.saveAndFlush(futureEvent);

        assertTrue(outboxEventRepository.existsByIdempotencyKey(dueKey));
        assertEquals(baselinePendingCount + 2, outboxEventRepository.countByStatus(OutboxEvent.Status.PENDING));

        List<OutboxEvent> ready = outboxEventRepository
                .findByStatusAndNextRetryAtLessThanEqualOrderByNextRetryAtAscIdAsc(
                        OutboxEvent.Status.PENDING, now, PageRequest.of(0, 50));
        assertTrue(ready.stream().anyMatch(e -> dueKey.equals(e.getIdempotencyKey())));
        assertFalse(ready.stream().anyMatch(e -> futureKey.equals(e.getIdempotencyKey())));

        OutboxEvent duplicate = buildOutboxEvent(dueKey, now.minusSeconds(10));
        assertThrows(DataIntegrityViolationException.class,
                () -> outboxEventRepository.saveAndFlush(duplicate));
    }

    // Kiểm tra cả chủ đơn và Employer cùng công ty đều đọc được timeline seed V3 theo thứ tự thời gian.
    @Test
    void seededDemoApplicationTimelineAccessibleByOwnerAndCompanyEmployerInChronologicalOrder() throws Exception {
        Long applicationId = findSeededApplicationId("john@gmail.com", "TechCorp Inc.", "IN_REVIEW");

        MvcResult seekerResult = mockMvc.perform(
                        get("/api/v1/users/job-applications/{applicationId}/timeline/jobseeker", applicationId)
                                .header("Authorization", bearer("john@gmail.com", ApplicationConstants.ROLE_JOB_SEEKER)))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode seekerTimeline = objectMapper.readTree(seekerResult.getResponse().getContentAsString());
        assertSeededInReviewTimeline(seekerTimeline, applicationId);

        MvcResult employerResult = mockMvc.perform(
                        get("/api/v1/jobs/applications/{applicationId}/timeline/employer", applicationId)
                                .header("Authorization", bearer("sanjana@gmail.com", ApplicationConstants.ROLE_EMPLOYER)))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode employerTimeline = objectMapper.readTree(employerResult.getResponse().getContentAsString());
        assertSeededInReviewTimeline(employerTimeline, applicationId);
    }

    // Kiểm tra sắp xếp phụ theo id ASC khi nhiều mốc chuyển trạng thái có cùng giây created_at.
    @Test
    void timelineOrdersSameSecondEventsDeterministicallyById() throws Exception {
        JobPortalUser seeker = createTestUser(ApplicationConstants.ROLE_JOB_SEEKER, "task10-order");
        Long jobId = jdbcTemplate.queryForObject("SELECT id FROM jobs ORDER BY id LIMIT 1", Long.class);
        assertNotNull(jobId);
        Job job = jobRepository.findById(jobId).orElseThrow();

        JobApplication application = new JobApplication();
        application.setUser(seeker);
        application.setJob(job);
        application.setAppliedAt(Instant.now().truncatedTo(ChronoUnit.SECONDS));
        application.setStatus("INTERVIEW");
        application.setCoverLetter("Timeline ordering test");
        JobApplication savedApp = jobApplicationRepository.saveAndFlush(application);
        createdApplicationIds.add(savedApp.getId());

        Instant sameSecond = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        statusHistoryRepository.saveAndFlush(buildHistory(savedApp, null, "PENDING", "Submitted", seeker.getEmail(), sameSecond));
        statusHistoryRepository.saveAndFlush(buildHistory(savedApp, "PENDING", "IN_REVIEW", "Screening", "sanjana@gmail.com", sameSecond));
        statusHistoryRepository.saveAndFlush(buildHistory(savedApp, "IN_REVIEW", "INTERVIEW", "Panel invite", "sanjana@gmail.com", sameSecond));

        MvcResult result = mockMvc.perform(
                        get("/api/v1/users/job-applications/{applicationId}/timeline/jobseeker", savedApp.getId())
                                .header("Authorization", bearer(seeker.getEmail(), ApplicationConstants.ROLE_JOB_SEEKER)))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode timeline = objectMapper.readTree(result.getResponse().getContentAsString());
        assertEquals(3, timeline.size());
        assertEquals("PENDING", timeline.get(0).get("toStatus").asText());
        assertEquals("IN_REVIEW", timeline.get(1).get("toStatus").asText());
        assertEquals("INTERVIEW", timeline.get(2).get("toStatus").asText());
        assertTrue(timeline.get(0).get("id").asLong() < timeline.get(1).get("id").asLong());
        assertTrue(timeline.get(1).get("id").asLong() < timeline.get(2).get("id").asLong());
    }

    // Kiểm tra chặn 401 khi thiếu token và chặn 403 khi sai vai trò trên cả 2 endpoint timeline.
    @Test
    void timelineRejectsUnauthenticatedAndWrongRoleRequests() throws Exception {
        Long applicationId = findSeededApplicationId("john@gmail.com", "TechCorp Inc.", "IN_REVIEW");
        String seekerAuth = bearer("john@gmail.com", ApplicationConstants.ROLE_JOB_SEEKER);
        String employerAuth = bearer("sanjana@gmail.com", ApplicationConstants.ROLE_EMPLOYER);
        String adminAuth = bearer("admin@gmail.com", ApplicationConstants.ROLE_ADMIN);

        mockMvc.perform(get("/api/v1/users/job-applications/{applicationId}/timeline/jobseeker", applicationId))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/jobs/applications/{applicationId}/timeline/employer", applicationId))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/v1/users/job-applications/{applicationId}/timeline/jobseeker", applicationId)
                        .header("Authorization", employerAuth))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/jobs/applications/{applicationId}/timeline/employer", applicationId)
                        .header("Authorization", seekerAuth))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/users/job-applications/{applicationId}/timeline/jobseeker", applicationId)
                        .header("Authorization", adminAuth))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/jobs/applications/{applicationId}/timeline/employer", applicationId)
                        .header("Authorization", adminAuth))
                .andExpect(status().isForbidden());
    }

    // Kiểm tra chặn 403 ProblemDetail khi gọi chéo chủ đơn/công ty/employer chưa gắn công ty và 404 khi thiếu đơn.
    @Test
    void timelineEnforcesStrictOwnershipAndReturns404ForMissingApplication() throws Exception {
        Long techCorpAppId = findSeededApplicationId("john@gmail.com", "TechCorp Inc.", "IN_REVIEW");
        Long googleAppId = findSeededApplicationId("john@gmail.com", "Google", "HIRED");

        JobPortalUser otherSeeker = createTestUser(ApplicationConstants.ROLE_JOB_SEEKER, "other-seeker");
        JobPortalUser orphanEmployer = createTestUser(ApplicationConstants.ROLE_EMPLOYER, "orphan-emp");

        mockMvc.perform(get("/api/v1/users/job-applications/{applicationId}/timeline/jobseeker", techCorpAppId)
                        .header("Authorization", bearer(otherSeeker.getEmail(), ApplicationConstants.ROLE_JOB_SEEKER)))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("urn:jobportal:error:forbidden"))
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.message").exists());

        mockMvc.perform(get("/api/v1/jobs/applications/{applicationId}/timeline/employer", googleAppId)
                        .header("Authorization", bearer("sanjana@gmail.com", ApplicationConstants.ROLE_EMPLOYER)))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("urn:jobportal:error:forbidden"))
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.message").exists());

        mockMvc.perform(get("/api/v1/jobs/applications/{applicationId}/timeline/employer", techCorpAppId)
                        .header("Authorization", bearer(orphanEmployer.getEmail(), ApplicationConstants.ROLE_EMPLOYER)))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("urn:jobportal:error:forbidden"))
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.message").exists());

        mockMvc.perform(get("/api/v1/users/job-applications/{applicationId}/timeline/jobseeker", 999999L)
                        .header("Authorization", bearer("john@gmail.com", ApplicationConstants.ROLE_JOB_SEEKER)))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("urn:jobportal:error:not-found"))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.message").exists());

        mockMvc.perform(get("/api/v1/jobs/applications/{applicationId}/timeline/employer", 999999L)
                        .header("Authorization", bearer("sanjana@gmail.com", ApplicationConstants.ROLE_EMPLOYER)))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("urn:jobportal:error:not-found"))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.message").exists());
    }

    private void assertSeededInReviewTimeline(JsonNode timeline, Long applicationId) {
        assertEquals(2, timeline.size());

        JsonNode first = timeline.get(0);
        assertEquals(applicationId, first.get("applicationId").asLong());
        assertTrue(first.get("fromStatus").isNull());
        assertEquals("PENDING", first.get("toStatus").asText());
        assertEquals("john@gmail.com", first.get("changedBy").asText());

        JsonNode second = timeline.get(1);
        assertEquals(applicationId, second.get("applicationId").asLong());
        assertEquals("PENDING", second.get("fromStatus").asText());
        assertEquals("IN_REVIEW", second.get("toStatus").asText());
        assertEquals("sanjana@gmail.com", second.get("changedBy").asText());
        assertFalse(second.get("note").asText("").isBlank());

        Instant firstTime = Instant.parse(first.get("createdAt").asText());
        Instant secondTime = Instant.parse(second.get("createdAt").asText());
        assertFalse(firstTime.isAfter(secondTime));
    }

    private Long findSeededApplicationId(String seekerEmail, String companyName, String status) {
        Long id = jdbcTemplate.queryForObject(
                """
                SELECT ja.id
                FROM job_applications ja
                JOIN users u ON u.id = ja.user_id
                JOIN jobs j ON j.id = ja.job_id
                JOIN companies c ON c.id = j.company_id
                WHERE u.email = ?
                  AND c.name = ?
                  AND ja.status = ?
                LIMIT 1
                """,
                Long.class,
                seekerEmail,
                companyName,
                status
        );
        assertNotNull(id, "Missing seeded application for " + seekerEmail + " at " + companyName + " with status " + status);
        return id;
    }

    private JobPortalUser createTestUser(String roleName, String prefix) {
        Role role = roleRepository.findRoleByName(roleName).orElseThrow();
        JobPortalUser user = new JobPortalUser();
        user.setName("Task10 Test User");
        user.setEmail(prefix + "-" + UUID.randomUUID() + "@example.com");
        user.setPasswordHash("test-hash");
        user.setMobileNumber(null);
        user.setRole(role);
        user.setCompany(null);
        JobPortalUser saved = userRepository.saveAndFlush(user);
        createdUserIds.add(saved.getId());
        return saved;
    }

    private ApplicationStatusHistory buildHistory(
            JobApplication application,
            String fromStatus,
            String toStatus,
            String note,
            String changedBy,
            Instant createdAt) {
        ApplicationStatusHistory history = new ApplicationStatusHistory();
        history.setApplication(application);
        history.setFromStatus(fromStatus);
        history.setToStatus(toStatus);
        history.setNote(note);
        history.setChangedBy(changedBy);
        history.setCreatedAt(createdAt);
        return history;
    }

    private OutboxEvent buildOutboxEvent(String idempotencyKey, Instant nextRetryAt) {
        OutboxEvent event = new OutboxEvent();
        event.setEventType("APPLICATION_STATUS_CHANGED");
        event.setAggregateId(1L);
        event.setPayloadJson("{\"applicationId\":1}");
        event.setIdempotencyKey(idempotencyKey);
        event.setStatus(OutboxEvent.Status.PENDING);
        event.setAttempts(0);
        event.setNextRetryAt(nextRetryAt);
        return event;
    }

    private String bearer(String email, String role) {
        SecretKey key = Keys.hmacShaKeyFor(TEST_SECRET.getBytes(StandardCharsets.UTF_8));
        Date now = new Date();
        String jwt = Jwts.builder()
                .claim("email", email)
                .claim("roles", role)
                .issuedAt(now)
                .expiration(new Date(now.getTime() + ONE_HOUR_MS))
                .signWith(key)
                .compact();
        return "Bearer " + jwt;
    }

    private Map<String, IndexInfo> readIndexes(String tableName) {
        Map<String, IndexInfo> result = new LinkedHashMap<>();
        jdbcTemplate.query("SHOW INDEX FROM " + tableName, rs -> {
            String keyName = rs.getString("Key_name");
            boolean unique = rs.getInt("Non_unique") == 0;
            int seq = rs.getInt("Seq_in_index");
            String columnName = rs.getString("Column_name");
            result.computeIfAbsent(keyName, ignored -> new IndexInfo(unique))
                    .columnsBySeq
                    .put(seq, columnName);
        });
        return result;
    }

    private void assertIndex(
            Map<String, IndexInfo> indexes,
            String indexName,
            List<String> expectedColumns,
            boolean expectedUnique) {
        IndexInfo info = indexes.get(indexName);
        assertNotNull(info, "Missing index: " + indexName);
        assertEquals(expectedUnique, info.unique, "Unexpected uniqueness for index: " + indexName);
        assertEquals(expectedColumns, new ArrayList<>(info.columnsBySeq.values()));
    }

    private static final class IndexInfo {
        private final boolean unique;
        private final Map<Integer, String> columnsBySeq = new TreeMap<>();

        private IndexInfo(boolean unique) {
            this.unique = unique;
        }
    }
}
