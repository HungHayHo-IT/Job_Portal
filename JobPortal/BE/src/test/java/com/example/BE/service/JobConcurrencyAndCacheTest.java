package com.example.BE.service;

import com.example.BE.company.service.ICompanyService;
import com.example.BE.constants.ApplicationConstants;
import com.example.BE.dto.ApplyJobRequestDto;
import com.example.BE.dto.CompanyDto;
import com.example.BE.dto.JobApplicationDto;
import com.example.BE.dto.JobDto;
import com.example.BE.entity.Company;
import com.example.BE.entity.Job;
import com.example.BE.entity.JobPortalUser;
import com.example.BE.entity.Role;
import com.example.BE.job.service.IJobService;
import com.example.BE.repository.CompanyRepository;
import com.example.BE.repository.JobPortalUserRepository;
import com.example.BE.repository.JobRepository;
import com.example.BE.repository.RoleRepository;
import com.example.BE.user.service.IUserService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.caffeine.CaffeineCache;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

// Integration test cho Task 6 chạy với MySQL thật + Flyway + Caffeine.
// Cố ý không gắn @Transactional ở class để mỗi thread công nhân mở và commit transaction độc lập như môi trường thật.
@SpringBootTest
@Tag("integration")
class JobConcurrencyAndCacheTest {

    private static final String EMPLOYER_EMAIL = "sanjana@gmail.com";
    private static final String COMPANY_NAME = "TechCorp Inc.";

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private CacheManager cacheManager;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JobRepository jobRepository;

    @Autowired
    private CompanyRepository companyRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private JobPortalUserRepository userRepository;

    @Autowired
    private IUserService userService;

    @Autowired
    private IJobService jobService;

    @Autowired
    private ICompanyService companyService;

    private final List<Long> createdJobIds = Collections.synchronizedList(new ArrayList<>());
    private final List<Long> createdUserIds = Collections.synchronizedList(new ArrayList<>());
    private final List<Long> createdApplicationIds = Collections.synchronizedList(new ArrayList<>());

    // Dọn toàn bộ dữ liệu test và xóa cache sau mỗi test để không làm bẩn dữ liệu seed của jobportaldb.
    @AfterEach
    void cleanup() {
        for (Long appId : createdApplicationIds) {
            jdbcTemplate.update("DELETE FROM outbox_events WHERE aggregate_id = ?", appId);
            jdbcTemplate.update("DELETE FROM application_status_history WHERE application_id = ?", appId);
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

        clearCache("public-companies");
        clearCache("jobs");
    }

    // Kiểm tra Flyway V4 đã tạo đủ 4 composite index trên bảng jobs với đúng thứ tự cột.
    @Test
    void v4MigrationCreatesExpectedSearchIndexesOnJobs() {
        Map<String, Map<Integer, String>> indexColumnsBySeq = new LinkedHashMap<>();
        jdbcTemplate.query("SHOW INDEX FROM jobs", rs -> {
            String keyName = rs.getString("Key_name");
            int seqInIndex = rs.getInt("Seq_in_index");
            String columnName = rs.getString("Column_name");
            indexColumnsBySeq
                    .computeIfAbsent(keyName, ignored -> new TreeMap<>())
                    .put(seqInIndex, columnName);
        });

        assertIndexColumns(indexColumnsBySeq, "idx_jobs_status_posted_date", List.of("status", "posted_date"));
        assertIndexColumns(indexColumnsBySeq, "idx_jobs_status_category_experience",
                List.of("status", "category", "experience_level"));
        assertIndexColumns(indexColumnsBySeq, "idx_jobs_status_work_type_remote",
                List.of("status", "work_type", "remote"));
        assertIndexColumns(indexColumnsBySeq, "idx_jobs_status_salary", List.of("status", "salary_min", "salary_max"));
    }

    // Kiểm tra atomic query xử lý đúng khi applications_count là NULL và không bao giờ giảm xuống âm.
    @Test
    void atomicCounterHandlesNullAndFloorsAtZero() {
        Long jobId = createTestJob(ApplicationConstants.ACTIVE_STATUS, 0);
        TransactionTemplate tx = new TransactionTemplate(transactionManager);

        jdbcTemplate.update("UPDATE jobs SET applications_count = NULL WHERE id = ?", jobId);
        tx.executeWithoutResult(status -> jobRepository.incrementApplicationsCount(jobId));
        assertEquals(1, readApplicationsCount(jobId));

        tx.executeWithoutResult(status -> jobRepository.decrementApplicationsCount(jobId));
        assertEquals(0, readApplicationsCount(jobId));

        tx.executeWithoutResult(status -> jobRepository.decrementApplicationsCount(jobId));
        assertEquals(0, readApplicationsCount(jobId));

        jdbcTemplate.update("UPDATE jobs SET applications_count = NULL WHERE id = ?", jobId);
        tx.executeWithoutResult(status -> jobRepository.decrementApplicationsCount(jobId));
        assertEquals(0, readApplicationsCount(jobId));
    }

    // Bắn 8 thread apply đồng thời rồi 8 thread withdraw đồng thời để kiểm chứng không mất lượt đếm, không deadlock và không âm.
    @Test
    void concurrentApplyAndWithdrawPreserveExactApplicationsCount() throws Exception {
        int threads = 8;
        Long jobId = createTestJob(ApplicationConstants.ACTIVE_STATUS, 0);
        List<String> seekerEmails = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            seekerEmails.add(createTestJobSeekerEmail());
        }

        List<JobApplicationDto> applyResults = runConcurrently(threads, index -> {
            String email = seekerEmails.get(index);
            return userService.applyForJob(email, new ApplyJobRequestDto(jobId, "Applying concurrently"));
        });
        assertEquals(threads, applyResults.size());
        for (JobApplicationDto dto : applyResults) {
            createdApplicationIds.add(dto.id());
            assertNotNull(dto.job());
            assertNotNull(dto.job().companyName());
            assertNotNull(dto.job().applicationsCount());
            assertTrue(dto.job().applicationsCount() >= 1);
        }
        assertEquals(threads, readApplicationsCount(jobId));
        Integer storedApps = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM job_applications WHERE job_id = ?", Integer.class, jobId);
        assertEquals(threads, storedApps);

        runConcurrently(threads, index -> {
            userService.withdrawApplication(seekerEmails.get(index), jobId);
            return null;
        });
        assertEquals(0, readApplicationsCount(jobId));

        jdbcTemplate.update("UPDATE jobs SET applications_count = 2 WHERE id = ?", jobId);
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        runConcurrently(threads, index -> {
            tx.executeWithoutResult(status -> jobRepository.decrementApplicationsCount(jobId));
            return null;
        });
        assertEquals(0, readApplicationsCount(jobId));
    }

    // Làm nóng 2 cache rồi tạo job mới: xác nhận cache public-companies và jobs đều bị xóa ngay.
    @Test
    void createJobEvictsPublicCompaniesAndJobsCaches() {
        companyService.getAllCompanies();
        companyRepository.fetchCompaniesWithJobsByStatus(ApplicationConstants.ACTIVE_STATUS);
        assertFalse(isCacheEmpty("public-companies"));
        assertFalse(isCacheEmpty("jobs"));

        JobDto payload = new JobDto(
                null,
                "Cache Eviction Test " + UUID.randomUUID(),
                null,
                null,
                null,
                "Remote",
                "Remote",
                "Full-time",
                "Technology",
                "Mid Level",
                BigDecimal.valueOf(80000),
                BigDecimal.valueOf(120000),
                "USD",
                "year",
                "Integration test job for cache eviction.",
                "[]",
                "[]",
                Instant.now(),
                null,
                0,
                false,
                false,
                true,
                "DRAFT");

        JobDto created = jobService.createJob(payload, EMPLOYER_EMAIL);
        assertNotNull(created.id());
        createdJobIds.add(created.id());

        assertTrue(isCacheEmpty("public-companies"));
        assertTrue(isCacheEmpty("jobs"));
    }

    // Làm nóng cache khi job đang ACTIVE, sau đó chuyển sang CLOSED: xác nhận cache bị xóa và lần đọc sau không còn job đó.
    @Test
    void updateJobStatusEvictsPublicCompaniesAndJobsCaches() {
        Long jobId = createTestJob(ApplicationConstants.ACTIVE_STATUS, 0);

        List<CompanyDto> initialCompanies = companyService.getAllCompanies();
        companyRepository.fetchCompaniesWithJobsByStatus(ApplicationConstants.ACTIVE_STATUS);
        assertFalse(isCacheEmpty("public-companies"));
        assertFalse(isCacheEmpty("jobs"));
        assertTrue(containsJobId(initialCompanies, jobId));

        jobService.updateJobStatus(jobId, "CLOSED", EMPLOYER_EMAIL);

        assertTrue(isCacheEmpty("public-companies"));
        assertTrue(isCacheEmpty("jobs"));

        List<CompanyDto> refreshedCompanies = companyService.getAllCompanies();
        assertFalse(containsJobId(refreshedCompanies, jobId));
    }

    private Long createTestJob(String status, int initialApplicationsCount) {
        Company company = companyRepository.findAll().stream()
                .filter(c -> COMPANY_NAME.equals(c.getName()))
                .findFirst()
                .orElseThrow();

        Job job = new Job();
        job.setTitle("Task6 Test Job " + UUID.randomUUID());
        job.setCompany(company);
        job.setLocation("San Francisco");
        job.setWorkType("Hybrid");
        job.setJobType("Full-time");
        job.setCategory("Technology");
        job.setExperienceLevel("Mid Level");
        job.setSalaryMin(BigDecimal.valueOf(90000));
        job.setSalaryMax(BigDecimal.valueOf(130000));
        job.setSalaryCurrency("USD");
        job.setSalaryPeriod("year");
        job.setDescription("Temporary test job for Task 6 verification.");
        job.setPostedDate(Instant.now());
        job.setApplicationsCount(initialApplicationsCount);
        job.setFeatured(false);
        job.setUrgent(false);
        job.setRemote(false);
        job.setStatus(status);

        Job saved = jobRepository.save(job);
        createdJobIds.add(saved.getId());
        return saved.getId();
    }

    private String createTestJobSeekerEmail() {
        Role role = roleRepository.findRoleByName(ApplicationConstants.ROLE_JOB_SEEKER).orElseThrow();
        String email = "task6-" + UUID.randomUUID() + "@example.com";
        JobPortalUser user = new JobPortalUser();
        user.setName("Task6 Seeker");
        user.setEmail(email);
        user.setPasswordHash("test-hash");
        user.setMobileNumber(null);
        user.setRole(role);
        JobPortalUser saved = userRepository.save(user);
        createdUserIds.add(saved.getId());
        return email;
    }

    private Integer readApplicationsCount(Long jobId) {
        return jdbcTemplate.queryForObject(
                "SELECT applications_count FROM jobs WHERE id = ?", Integer.class, jobId);
    }

    private boolean containsJobId(List<CompanyDto> companies, Long jobId) {
        return companies.stream()
                .filter(c -> c.jobs() != null)
                .flatMap(c -> c.jobs().stream())
                .anyMatch(j -> jobId.equals(j.id()));
    }

    private boolean isCacheEmpty(String cacheName) {
        Cache cache = cacheManager.getCache(cacheName);
        assertNotNull(cache, "Expected cache to exist: " + cacheName);
        CaffeineCache caffeineCache = (CaffeineCache) cache;
        return caffeineCache.getNativeCache().asMap().isEmpty();
    }

    private void clearCache(String cacheName) {
        Cache cache = cacheManager.getCache(cacheName);
        if (cache != null) {
            cache.clear();
        }
    }

    private void assertIndexColumns(Map<String, Map<Integer, String>> indexColumnsBySeq,
            String indexName,
            List<String> expectedColumns) {
        Map<Integer, String> columnsBySeq = indexColumnsBySeq.get(indexName);
        assertNotNull(columnsBySeq, "Missing index: " + indexName);
        assertEquals(expectedColumns, new ArrayList<>(columnsBySeq.values()));
    }

    @FunctionalInterface
    private interface IndexedTask<T> {
        T run(int index) throws Exception;
    }

    // Chạy đồng thời nhiều thread bằng 2 CountDownLatch:
    // readyLatch đợi cả N thread sẵn sàng, sau đó startLatch mở cùng lúc để tối đa hóa tranh chấp lock dưới DB.
    private <T> List<T> runConcurrently(int threads, IndexedTask<T> task) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch readyLatch = new CountDownLatch(threads);
        CountDownLatch startLatch = new CountDownLatch(1);
        List<Future<T>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < threads; i++) {
                final int index = i;
                futures.add(executor.submit(() -> {
                    readyLatch.countDown();
                    startLatch.await();
                    return task.run(index);
                }));
            }
            assertTrue(readyLatch.await(10, TimeUnit.SECONDS));
            startLatch.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) {
                results.add(future.get(15, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            executor.shutdownNow();
        }
    }
}
