package com.example.BE.controller;

import com.example.BE.entity.Company;
import com.example.BE.entity.Job;
import com.example.BE.repository.CompanyRepository;
import com.example.BE.repository.JobRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Integration test cho API tìm kiếm/phân trang và chi tiết job công khai trên MySQL thật.
@SpringBootTest
@AutoConfigureMockMvc
@Tag("integration")
@TestPropertySource(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
class JobSearchApiTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @Autowired
    private CacheManager cacheManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private JobRepository jobRepository;

    @Autowired
    private CompanyRepository companyRepository;

    private final List<Long> createdJobIds = new ArrayList<>();

    @BeforeEach
    void resetCacheBefore() {
        clearJobsCache();
    }

    @AfterEach
    void cleanupAfter() {
        for (Long jobId : createdJobIds) {
            jdbcTemplate.update("DELETE FROM jobs WHERE id = ?", jobId);
        }
        createdJobIds.clear();
        clearJobsCache();
    }

    // Kiểm tra phân trang mặc định 20 job, không bị N+1 nhờ EntityGraph và lần gọi lặp lại trúng cache "jobs".
    @Test
    void defaultPaginationReturns20JobsWithMetadataNoNPlusOneAndUsesJobsCache() throws Exception {
        Statistics stats = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        stats.setStatisticsEnabled(true);
        stats.clear();

        mockMvc.perform(get("/api/v1/jobs/public").param("page", "0").param("size", "20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(20))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalElements").value(1000))
                .andExpect(jsonPath("$.totalPages").value(50))
                .andExpect(jsonPath("$.hasNext").value(true))
                .andExpect(jsonPath("$.content[0].companyName").isNotEmpty());

        long firstCallQueries = stats.getPrepareStatementCount();
        assertTrue(firstCallQueries <= 2, "Expected at most 2 SQL statements (data + count), got: " + firstCallQueries);

        stats.clear();
        mockMvc.perform(get("/api/v1/jobs/public").param("page", "0").param("size", "20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(20));

        assertEquals(0, stats.getPrepareStatementCount(), "Second identical request should hit Caffeine cache");
    }

    // Kiểm tra chặn size tối đa 50, chuẩn hóa page âm/size <= 0 và cờ hasNext ở trang cuối.
    @Test
    void sizeExceedingMaxIsClampedTo50AndInvalidParamsNormalize() throws Exception {
        mockMvc.perform(get("/api/v1/jobs/public").param("page", "0").param("size", "100"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.size").value(50))
                .andExpect(jsonPath("$.content.length()").value(50))
                .andExpect(jsonPath("$.totalPages").value(20));

        mockMvc.perform(get("/api/v1/jobs/public").param("page", "-2").param("size", "0"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.content.length()").value(20));

        mockMvc.perform(get("/api/v1/jobs/public").param("page", "49").param("size", "20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(49))
                .andExpect(jsonPath("$.content.length()").value(20))
                .andExpect(jsonPath("$.hasNext").value(false));
    }

    // Kiểm tra từng bộ lọc đơn lẻ (q theo title/company, location, category, experienceLevel, workType, salaryMin, remote).
    @Test
    void individualFiltersReturnMatchingJobs() throws Exception {
        JsonNode devByTitle = getJson("/api/v1/jobs/public?q=Developer&size=50");
        assertTrue(devByTitle.get("totalElements").asLong() > 0);
        for (JsonNode job : devByTitle.get("content")) {
            boolean matches = job.get("title").asText().toLowerCase().contains("developer")
                    || job.get("companyName").asText().toLowerCase().contains("developer");
            assertTrue(matches);
        }

        JsonNode googleByCompany = getJson("/api/v1/jobs/public?q=google&size=50");
        assertTrue(googleByCompany.get("totalElements").asLong() > 0);
        for (JsonNode job : googleByCompany.get("content")) {
            boolean matches = job.get("title").asText().toLowerCase().contains("google")
                    || job.get("companyName").asText().toLowerCase().contains("google");
            assertTrue(matches);
        }

        JsonNode london = getJson("/api/v1/jobs/public?location=London&size=50");
        assertTrue(london.get("totalElements").asLong() > 0);
        for (JsonNode job : london.get("content")) {
            assertTrue(job.get("location").asText().toLowerCase().contains("london"));
        }

        JsonNode tech = getJson("/api/v1/jobs/public?category=Technology&size=20");
        assertEquals(114, tech.get("totalElements").asLong());
        for (JsonNode job : tech.get("content")) {
            assertEquals("Technology", job.get("category").asText());
        }

        JsonNode senior = getJson("/api/v1/jobs/public?experienceLevel=Senior Level&size=20");
        assertEquals(256, senior.get("totalElements").asLong());
        for (JsonNode job : senior.get("content")) {
            assertEquals("Senior Level", job.get("experienceLevel").asText());
        }

        JsonNode remoteWorkType = getJson("/api/v1/jobs/public?workType=Remote&size=20");
        assertEquals(311, remoteWorkType.get("totalElements").asLong());
        for (JsonNode job : remoteWorkType.get("content")) {
            assertEquals("Remote", job.get("workType").asText());
        }

        JsonNode salary = getJson("/api/v1/jobs/public?salaryMin=150000&size=20");
        assertTrue(salary.get("totalElements").asLong() > 0);
        for (JsonNode job : salary.get("content")) {
            assertTrue(job.get("salaryMin").decimalValue().compareTo(BigDecimal.valueOf(150000)) >= 0);
        }

        JsonNode remoteOnly = getJson("/api/v1/jobs/public?remote=true&size=20");
        assertEquals(495, remoteOnly.get("totalElements").asLong());
        for (JsonNode job : remoteOnly.get("content")) {
            assertTrue(job.get("remote").asBoolean());
        }

        JsonNode nonRemote = getJson("/api/v1/jobs/public?remote=false&size=20");
        assertEquals(505, nonRemote.get("totalElements").asLong());
        for (JsonNode job : nonRemote.get("content")) {
            assertFalse(job.get("remote").asBoolean());
        }
    }

    // Kiểm tra kết hợp nhiều filter cùng lúc và toàn bộ tùy chọn sort (gồm fallback khi sort không hợp lệ).
    @Test
    void combinedFiltersAndAllSortOptionsWork() throws Exception {
        JsonNode combined = getJson(
                "/api/v1/jobs/public?category=Technology&remote=true&salaryMin=100000&sort=salary-high&page=0&size=10");
        assertTrue(combined.get("content").size() > 0);
        assertTrue(combined.get("content").size() <= 10);
        BigDecimal prevSalaryMax = null;
        for (JsonNode job : combined.get("content")) {
            assertEquals("Technology", job.get("category").asText());
            assertTrue(job.get("remote").asBoolean());
            assertTrue(job.get("salaryMin").decimalValue().compareTo(BigDecimal.valueOf(100000)) >= 0);
            BigDecimal currentMax = job.get("salaryMax").decimalValue();
            if (prevSalaryMax != null) {
                assertTrue(prevSalaryMax.compareTo(currentMax) >= 0);
            }
            prevSalaryMax = currentMax;
        }

        JsonNode recent = getJson("/api/v1/jobs/public?sort=recent&page=0&size=20");
        assertSortedByPostedDateDesc(recent.get("content"));

        JsonNode unknownSort = getJson("/api/v1/jobs/public?sort=unknown&page=0&size=20");
        assertSortedByPostedDateDesc(unknownSort.get("content"));

        JsonNode salaryLow = getJson("/api/v1/jobs/public?sort=salary-low&page=0&size=20");
        BigDecimal prevSalaryMin = null;
        for (JsonNode job : salaryLow.get("content")) {
            BigDecimal currentMin = job.get("salaryMin").decimalValue();
            if (prevSalaryMin != null) {
                assertTrue(prevSalaryMin.compareTo(currentMin) <= 0);
            }
            prevSalaryMin = currentMin;
        }

        JsonNode byCompany = getJson("/api/v1/jobs/public?sort=company&page=0&size=20");
        String prevCompany = null;
        for (JsonNode job : byCompany.get("content")) {
            String currentCompany = job.get("companyName").asText();
            if (prevCompany != null) {
                assertTrue(prevCompany.compareToIgnoreCase(currentCompany) <= 0);
            }
            prevCompany = currentCompany;
        }
    }

    // Kiểm tra chi tiết job công khai bỏ qua header Authorization rác, trả 404 ProblemDetail khi thiếu hoặc DRAFT.
    @Test
    void publicJobDetailReturnsJobAndReturns404ProblemDetailForMissingOrDraft() throws Exception {
        mockMvc.perform(get("/api/v1/jobs/1/public").header("Authorization", "BadHeader"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.companyName").isNotEmpty());

        mockMvc.perform(get("/api/v1/jobs/999999/public"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("urn:jobportal:error:not-found"))
                .andExpect(jsonPath("$.title").value("Resource Not Found"))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.detail").value("Job not found: 999999"))
                .andExpect(jsonPath("$.message").value("Job not found: 999999"));

        String draftTitle = "Task7DraftOnly-" + UUID.randomUUID();
        Long draftJobId = createDraftJob(draftTitle);

        mockMvc.perform(get("/api/v1/jobs/{id}/public", draftJobId))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.message").value("Job not found: " + draftJobId));

        mockMvc.perform(get("/api/v1/jobs/public").param("q", draftTitle))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    private void assertSortedByPostedDateDesc(JsonNode content) {
        Instant prev = null;
        for (JsonNode job : content) {
            Instant current = Instant.parse(job.get("postedDate").asText());
            if (prev != null) {
                assertTrue(!prev.isBefore(current), "Expected postedDate descending");
            }
            prev = current;
        }
    }

    private JsonNode getJson(String uri) throws Exception {
        MvcResult result = mockMvc.perform(get(uri))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private Long createDraftJob(String title) {
        Company company = companyRepository.findAll().stream().findFirst().orElseThrow();
        Job job = new Job();
        job.setTitle(title);
        job.setCompany(company);
        job.setLocation("Remote");
        job.setWorkType("Remote");
        job.setJobType("Full-time");
        job.setCategory("Technology");
        job.setExperienceLevel("Mid Level");
        job.setSalaryMin(BigDecimal.valueOf(80000));
        job.setSalaryMax(BigDecimal.valueOf(120000));
        job.setSalaryCurrency("USD");
        job.setSalaryPeriod("year");
        job.setDescription("Temporary draft job for Task 7 verification.");
        job.setPostedDate(Instant.now());
        job.setApplicationsCount(0);
        job.setFeatured(false);
        job.setUrgent(false);
        job.setRemote(true);
        job.setStatus("DRAFT");
        Job saved = jobRepository.save(job);
        createdJobIds.add(saved.getId());
        return saved.getId();
    }

    private void clearJobsCache() {
        Cache cache = cacheManager.getCache("jobs");
        if (cache != null) {
            cache.clear();
        }
    }
}
