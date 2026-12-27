package com.example.BE.outbox;

import com.example.BE.constants.ApplicationConstants;
import com.example.BE.dto.ApplyJobRequestDto;
import com.example.BE.dto.JobApplicationDto;
import com.example.BE.dto.JobApplicationStatus;
import com.example.BE.dto.UpdateJobApplicationDto;
import com.example.BE.entity.Company;
import com.example.BE.entity.Job;
import com.example.BE.entity.JobPortalUser;
import com.example.BE.entity.OutboxEvent;
import com.example.BE.entity.Role;
import com.example.BE.job.service.IJobService;
import com.example.BE.outbox.EmailSender.EmailMessage;
import com.example.BE.repository.CompanyRepository;
import com.example.BE.repository.JobPortalUserRepository;
import com.example.BE.repository.JobRepository;
import com.example.BE.repository.OutboxEventRepository;
import com.example.BE.repository.RoleRepository;
import com.example.BE.user.service.IUserService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

// Integration test cho Transactional Outbox, retry/backoff, rollback nguyên tử và BrevoEmailSender (mock HTTP).
@SpringBootTest
@Tag("integration")
@TestPropertySource(properties = {
        "outbox.relay.enabled=false",
        "brevo.api.key=",
        "brevo.sender.email=",
        "outbox.relay.max-attempts=5",
        "outbox.relay.base-backoff-seconds=30"
})
class OutboxRelayWorkerTest {

    private static final String EMPLOYER_EMAIL = "sanjana@gmail.com";
    private static final String COMPANY_NAME = "TechCorp Inc.";

    @Autowired
    private IUserService userService;

    @Autowired
    private IJobService jobService;

    @Autowired
    private OutboxRelayWorker outboxRelayWorker;

    @Autowired
    private JobRepository jobRepository;

    @Autowired
    private CompanyRepository companyRepository;

    @Autowired
    private JobPortalUserRepository userRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @SpyBean
    private EmailSender emailSender;

    @SpyBean
    private OutboxEventRepository outboxEventRepository;

    private final List<String> createdIdempotencyKeys = new ArrayList<>();
    private final List<Long> createdApplicationIds = new ArrayList<>();
    private final List<Long> createdJobIds = new ArrayList<>();
    private final List<Long> createdUserIds = new ArrayList<>();

    // Reset spy và dọn dữ liệu tạm theo đúng thứ tự khóa ngoại sau mỗi test.
    @AfterEach
    void cleanup() {
        Mockito.reset(emailSender, outboxEventRepository);

        for (String key : createdIdempotencyKeys) {
            jdbcTemplate.update("DELETE FROM outbox_events WHERE idempotency_key = ?", key);
        }
        createdIdempotencyKeys.clear();

        for (Long appId : createdApplicationIds) {
            jdbcTemplate.update("DELETE FROM outbox_events WHERE aggregate_id = ?", appId);
            jdbcTemplate.update("DELETE FROM application_status_history WHERE application_id = ?", appId);
            jdbcTemplate.update("DELETE FROM job_applications WHERE id = ?", appId);
        }
        createdApplicationIds.clear();

        for (Long jobId : createdJobIds) {
            jdbcTemplate.update("DELETE FROM job_applications WHERE job_id = ?", jobId);
            jdbcTemplate.update("DELETE FROM jobs WHERE id = ?", jobId);
        }
        createdJobIds.clear();

        for (Long userId : createdUserIds) {
            jdbcTemplate.update("DELETE FROM job_applications WHERE user_id = ?", userId);
            jdbcTemplate.update("DELETE FROM users WHERE id = ?", userId);
        }
        createdUserIds.clear();
    }

    // Kiểm tra khi bỏ trống BREVO_API_KEY thì chọn NoOpLogEmailSender và đánh dấu cả 2 sự kiện sang SENT.
    @Test
    void noOpEmailSenderIsSelectedWhenBrevoKeyBlankAndMarksEventsSent() {
        assertInstanceOf(NoOpLogEmailSender.class, emailSender);

        Long jobId = createTestJob();
        String seekerEmail = createTestJobSeekerEmail();

        JobApplicationDto applied = userService.applyForJob(
                seekerEmail, new ApplyJobRequestDto(jobId, "Applying for Task 11"));
        Long appId = applied.id();
        createdApplicationIds.add(appId);

        assertEquals(1, countHistory(appId));
        OutboxEvent submittedEvent = findSingleEventByKey(OutboxService.EVENT_APPLICATION_SUBMITTED + ":" + appId);
        assertEquals(OutboxEvent.Status.PENDING, submittedEvent.getStatus());

        boolean updated = jobService.updateJobApplication(
                new UpdateJobApplicationDto(appId, JobApplicationStatus.IN_REVIEW, "Strong profile"),
                EMPLOYER_EMAIL);
        assertTrue(updated);
        assertEquals(2, countHistory(appId));

        List<OutboxEvent> appEvents = findEventsByAggregateId(appId);
        assertEquals(2, appEvents.size());
        OutboxEvent updatedEvent = appEvents.stream()
                .filter(e -> OutboxService.EVENT_APPLICATION_STATUS_UPDATED.equals(e.getEventType()))
                .findFirst()
                .orElseThrow();
        assertEquals(OutboxEvent.Status.PENDING, updatedEvent.getStatus());

        int processed = outboxRelayWorker.processPendingEvents();
        assertEquals(2, processed);

        OutboxEvent reloadedSubmitted = outboxEventRepository.findById(submittedEvent.getId()).orElseThrow();
        OutboxEvent reloadedUpdated = outboxEventRepository.findById(updatedEvent.getId()).orElseThrow();
        assertEquals(OutboxEvent.Status.SENT, reloadedSubmitted.getStatus());
        assertEquals(OutboxEvent.Status.SENT, reloadedUpdated.getStatus());
        assertNull(reloadedSubmitted.getLastError());
        assertNull(reloadedUpdated.getLastError());
        assertEquals(0, reloadedSubmitted.getAttempts());
        assertEquals(0, reloadedUpdated.getAttempts());
    }

    // Kiểm tra khi ghi outbox lỗi lúc nộp đơn thì rollback cả applications_count, job_applications và status_history.
    @Test
    void applyForJobRollsBackAllTablesWhenOutboxSaveFails() {
        Long jobId = createTestJob();
        String seekerEmail = createTestJobSeekerEmail();
        Integer baselineOutboxRows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM outbox_events", Integer.class);

        doThrow(new RuntimeException("Simulated outbox failure"))
                .when(outboxEventRepository)
                .save(any(OutboxEvent.class));

        assertThrows(RuntimeException.class,
                () -> userService.applyForJob(seekerEmail, new ApplyJobRequestDto(jobId, "Rollback test")));

        Integer count = jdbcTemplate.queryForObject(
                "SELECT applications_count FROM jobs WHERE id = ?", Integer.class, jobId);
        Integer apps = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM job_applications WHERE job_id = ?", Integer.class, jobId);
        Integer historyRows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM application_status_history ash " +
                        "JOIN job_applications ja ON ja.id = ash.application_id WHERE ja.job_id = ?",
                Integer.class, jobId);
        Integer outboxRows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM outbox_events", Integer.class);

        assertEquals(0, count);
        assertEquals(0, apps);
        assertEquals(0, historyRows);
        assertEquals(baselineOutboxRows, outboxRows);
    }

    // Kiểm tra khi ghi outbox lỗi lúc Employer đổi trạng thái thì rollback cả status, status_history và outbox.
    @Test
    void updateJobApplicationRollsBackAllTablesWhenOutboxSaveFails() {
        Long jobId = createTestJob();
        String seekerEmail = createTestJobSeekerEmail();
        JobApplicationDto applied = userService.applyForJob(
                seekerEmail, new ApplyJobRequestDto(jobId, "Initial apply"));
        Long appId = applied.id();
        createdApplicationIds.add(appId);

        doThrow(new RuntimeException("Simulated outbox failure"))
                .when(outboxEventRepository)
                .save(any(OutboxEvent.class));

        assertThrows(RuntimeException.class, () -> jobService.updateJobApplication(
                new UpdateJobApplicationDto(appId, JobApplicationStatus.IN_REVIEW, "Should rollback"),
                EMPLOYER_EMAIL));

        String currentStatus = jdbcTemplate.queryForObject(
                "SELECT status FROM job_applications WHERE id = ?", String.class, appId);
        Integer statusUpdateEvents = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM outbox_events WHERE aggregate_id = ? AND event_type = ?",
                Integer.class, appId, OutboxService.EVENT_APPLICATION_STATUS_UPDATED);

        assertEquals("PENDING", currentStatus);
        assertEquals(1, countHistory(appId));
        assertEquals(0, statusUpdateEvents);
    }

    // Kiểm tra lỗi gửi email tạm thời không rollback đơn, retry theo backoff mũ và chuyển FAILED sau 5 lần.
    @Test
    void transientFailureRetriesWithBackoffAndTransitionsToFailedAfterMaxAttemptsWithoutRollingBackApplication() {
        Long jobId = createTestJob();
        String seekerEmail = createTestJobSeekerEmail();
        JobApplicationDto applied = userService.applyForJob(
                seekerEmail, new ApplyJobRequestDto(jobId, "Retry test"));
        Long appId = applied.id();
        createdApplicationIds.add(appId);

        OutboxEvent event = findSingleEventByKey(OutboxService.EVENT_APPLICATION_SUBMITTED + ":" + appId);

        doThrow(new IllegalStateException("Simulated temporary SMTP failure"))
                .when(emailSender)
                .send(any(EmailMessage.class));

        long[] minDelaySeconds = {25L, 55L, 115L, 235L};
        for (int attempt = 1; attempt <= 4; attempt++) {
            Instant beforeAttempt = Instant.now().truncatedTo(ChronoUnit.SECONDS);
            int processed = outboxRelayWorker.processPendingEvents();
            assertEquals(1, processed);

            OutboxEvent reloaded = outboxEventRepository.findById(event.getId()).orElseThrow();
            assertEquals(OutboxEvent.Status.PENDING, reloaded.getStatus());
            assertEquals(attempt, reloaded.getAttempts());
            assertNotNull(reloaded.getLastError());
            assertFalse(reloaded.getLastError().isBlank());
            long scheduledDelay = Duration.between(beforeAttempt, reloaded.getNextRetryAt()).getSeconds();
            assertTrue(scheduledDelay >= minDelaySeconds[attempt - 1],
                    "Expected backoff >= " + minDelaySeconds[attempt - 1] + "s on attempt " + attempt + ", got "
                            + scheduledDelay + "s");

            // Kéo next_retry_at về quá khứ để mô phỏng đã đến hạn thử lại ở vòng kế tiếp.
            jdbcTemplate.update(
                    "UPDATE outbox_events SET next_retry_at = ? WHERE id = ?",
                    Instant.now().minusSeconds(5),
                    event.getId());
        }

        int finalProcessed = outboxRelayWorker.processPendingEvents();
        assertEquals(1, finalProcessed);

        OutboxEvent failedEvent = outboxEventRepository.findById(event.getId()).orElseThrow();
        assertEquals(OutboxEvent.Status.FAILED, failedEvent.getStatus());
        assertEquals(5, failedEvent.getAttempts());
        assertNotNull(failedEvent.getLastError());
        assertTrue(failedEvent.getLastError().contains("Simulated temporary SMTP failure"));

        Integer appExists = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM job_applications WHERE id = ?", Integer.class, appId);
        assertEquals(1, appExists);

        // Sự kiện đã FAILED không được worker nhặt lại.
        assertEquals(0, outboxRelayWorker.processPendingEvents());
    }

    // Kiểm tra worker giới hạn tối đa 10 sự kiện mỗi batch và bỏ qua sự kiện chưa tới hạn.
    @Test
    void batchSizeCapsAtTenAndSkipsFutureEvents() {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        for (int i = 0; i < 12; i++) {
            String key = "task11-batch-due-" + i + "-" + UUID.randomUUID();
            createdIdempotencyKeys.add(key);
            saveSyntheticEvent(key, now.minusSeconds(10));
        }
        String futureKey = "task11-batch-future-" + UUID.randomUUID();
        createdIdempotencyKeys.add(futureKey);
        saveSyntheticEvent(futureKey, now.plusSeconds(3600));

        assertEquals(10, outboxRelayWorker.processPendingEvents());
        assertEquals(2, outboxRelayWorker.processPendingEvents());
        assertEquals(0, outboxRelayWorker.processPendingEvents());

        OutboxEvent futureEvent = findSingleEventByKey(futureKey);
        assertEquals(OutboxEvent.Status.PENDING, futureEvent.getStatus());
    }

    // Kiểm tra BrevoEmailSender gửi đúng header/JSON và che API key khi Brevo trả HTTP 500.
    @Test
    void brevoEmailSenderSendsExpectedPayloadAndSanitizesErrorsWithoutLeakingApiKey() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        String apiUrl = "https://api.brevo.com/v3/smtp/email";
        String fakeKey = "secret-test-key-xyz";

        BrevoEmailSender sender = new BrevoEmailSender(builder, apiUrl, fakeKey, "noreply@jobportal.local",
                "Job Portal");
        EmailMessage message = new EmailMessage(
                10L,
                OutboxService.EVENT_APPLICATION_STATUS_UPDATED,
                "candidate@example.com",
                "Candidate",
                "Status Updated",
                "Your application moved to IN_REVIEW");

        server.expect(requestTo(apiUrl))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("api-key", fakeKey))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(content().string(containsString("noreply@jobportal.local")))
                .andExpect(content().string(containsString("candidate@example.com")))
                .andExpect(content().string(containsString("Status Updated")))
                .andExpect(content().string(containsString("Your application moved to IN_REVIEW")))
                .andRespond(withSuccess("{\"messageId\":\"ok\"}", MediaType.APPLICATION_JSON));

        sender.send(message);
        server.verify();

        server.reset();
        server.expect(requestTo(apiUrl))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withServerError());

        IllegalStateException ex = assertThrows(IllegalStateException.class, () -> sender.send(message));
        assertTrue(ex.getMessage().contains("500"));
        assertFalse(ex.getMessage().contains(fakeKey));
        server.verify();
    }

    private void saveSyntheticEvent(String idempotencyKey, Instant nextRetryAt) {
        OutboxEvent event = new OutboxEvent();
        event.setEventType(OutboxService.EVENT_APPLICATION_SUBMITTED);
        event.setAggregateId(999999L);
        event.setIdempotencyKey(idempotencyKey);
        event.setPayloadJson("{\"applicationId\":999999,\"eventType\":\"APPLICATION_SUBMITTED\","
                + "\"recipientEmail\":\"demo@example.com\",\"recipientName\":\"Demo\","
                + "\"jobTitle\":\"Backend Engineer\",\"companyName\":\"TechCorp Inc.\","
                + "\"fromStatus\":null,\"toStatus\":\"PENDING\",\"note\":\"Synthetic\"}");
        event.setStatus(OutboxEvent.Status.PENDING);
        event.setAttempts(0);
        event.setNextRetryAt(nextRetryAt);
        outboxEventRepository.saveAndFlush(event);
    }

    private OutboxEvent findSingleEventByKey(String key) {
        return outboxEventRepository.findAll().stream()
                .filter(e -> key.equals(e.getIdempotencyKey()))
                .findFirst()
                .orElseThrow();
    }

    private List<OutboxEvent> findEventsByAggregateId(Long aggregateId) {
        return outboxEventRepository.findAll().stream()
                .filter(e -> aggregateId.equals(e.getAggregateId()))
                .toList();
    }

    private int countHistory(Long applicationId) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM application_status_history WHERE application_id = ?",
                Integer.class,
                applicationId);
        return count == null ? 0 : count;
    }

    private Long createTestJob() {
        Company company = companyRepository.findAll().stream()
                .filter(c -> COMPANY_NAME.equals(c.getName()))
                .findFirst()
                .orElseThrow();

        Job job = new Job();
        job.setTitle("Task11 Test Job " + UUID.randomUUID());
        job.setCompany(company);
        job.setLocation("Remote");
        job.setWorkType("Remote");
        job.setJobType("Full-time");
        job.setCategory("Technology");
        job.setExperienceLevel("Mid Level");
        job.setSalaryMin(BigDecimal.valueOf(90000));
        job.setSalaryMax(BigDecimal.valueOf(130000));
        job.setSalaryCurrency("USD");
        job.setSalaryPeriod("year");
        job.setDescription("Temporary test job for Task 11 verification.");
        job.setPostedDate(Instant.now());
        job.setApplicationsCount(0);
        job.setFeatured(false);
        job.setUrgent(false);
        job.setRemote(true);
        job.setStatus(ApplicationConstants.ACTIVE_STATUS);

        Job saved = jobRepository.saveAndFlush(job);
        createdJobIds.add(saved.getId());
        return saved.getId();
    }

    private String createTestJobSeekerEmail() {
        Role role = roleRepository.findRoleByName(ApplicationConstants.ROLE_JOB_SEEKER).orElseThrow();
        String email = "task11-" + UUID.randomUUID() + "@example.com";
        JobPortalUser user = new JobPortalUser();
        user.setName("Task11 Seeker");
        user.setEmail(email);
        user.setPasswordHash("test-hash");
        user.setMobileNumber(null);
        user.setRole(role);
        JobPortalUser saved = userRepository.saveAndFlush(user);
        createdUserIds.add(saved.getId());
        return email;
    }
}
