package com.example.BE.security;

import com.example.BE.auth.AuthController;
import com.example.BE.company.controller.CompanyController;
import com.example.BE.company.service.ICompanyService;
import com.example.BE.dto.JobApplicationDto;
import com.example.BE.job.controller.JobController;
import com.example.BE.job.service.IJobService;
import com.example.BE.repository.JobPortalUserRepository;
import com.example.BE.repository.RoleRepository;
import com.example.BE.security.filter.RateLimitFilter;
import com.example.BE.security.util.JwtUtil;
import com.example.BE.user.controller.UserController;
import com.example.BE.user.service.IUserService;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Kiểm chứng Bucket4j RateLimitFilter trên tầng web và giới hạn dung lượng Caffeine cache.
@WebMvcTest(controllers = {
        AuthController.class,
        CompanyController.class,
        JobController.class,
        UserController.class
})
@Import(JobPortalSecurityConfig.class)
@TestPropertySource(properties = {
        "JWT_SECRET=test-jwt-secret-key-at-least-32-bytes-long-for-hs256",
        "app.cors.allowed-origins=http://localhost:5173",
        "app.cors.allowed-methods=*",
        "app.cors.allowed-headers=*",
        "app.cors.allow-credentials=true",
        "app.cors.max-age=3600",
        "rate-limit.enabled=true",
        "rate-limit.auth.requests-per-minute=10",
        "rate-limit.apply.requests-per-minute=5",
        "rate-limit.status-update.requests-per-minute=5"
})
class RateLimitFilterTest {

    private static final String TEST_SECRET = "test-jwt-secret-key-at-least-32-bytes-long-for-hs256";
    private static final long ONE_HOUR_MS = 3_600_000L;

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private AuthenticationProvider authenticationProvider;

    @MockBean
    private RoleRepository roleRepository;

    @MockBean
    private JobPortalUserRepository jobPortalUserRepository;

    @MockBean
    private JwtUtil jwtUtil;

    @MockBean
    private ICompanyService companyService;

    @MockBean
    private IJobService jobService;

    @MockBean
    private IUserService userService;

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

    private JobApplicationDto emptyApplicationDto() {
        return new JobApplicationDto(1L, 1L, "Test", "seeker@example.com", null,
                null, null, null, "PENDING", "test", null);
    }

    // Kiểm tra route /api/v1/auth/** cho phép 10 req/phút/IP, từ req 11 trả 429 kèm Retry-After và cô lập IP khác.
    @Test
    void authEndpointAllowsTenRequestsPerIpThenReturns429WithRetryAfterAndIsolatesOtherIp() throws Exception {
        when(authenticationProvider.supports(UsernamePasswordAuthenticationToken.class)).thenReturn(true);
        when(authenticationProvider.authenticate(any()))
                .thenThrow(new BadCredentialsException("Bad credentials"));

        String body = "{\"username\":\"john@gmail.com\",\"password\":\"wrong\"}";
        for (int i = 0; i < 10; i++) {
            mockMvc.perform(post("/api/v1/auth/login/public")
                            .with(req -> {
                                req.setRemoteAddr("198.51.100.10");
                                return req;
                            })
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isUnauthorized())
                    .andExpect(header().string("X-Rate-Limit-Remaining", String.valueOf(9 - i)));
        }

        for (int i = 0; i < 2; i++) {
            mockMvc.perform(post("/api/v1/auth/login/public")
                            .with(req -> {
                                req.setRemoteAddr("198.51.100.10");
                                return req;
                            })
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isTooManyRequests())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(header().string("X-Rate-Limit-Remaining", "0"))
                    .andExpect(header().exists("Retry-After"))
                    .andExpect(jsonPath("$.status").value(429))
                    .andExpect(jsonPath("$.message").isNotEmpty());
        }

        mockMvc.perform(post("/api/v1/auth/login/public")
                        .with(req -> {
                            req.setRemoteAddr("198.51.100.11");
                            return req;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("X-Rate-Limit-Remaining", "9"));
    }

    // Kiểm tra POST apply giới hạn 5 req/phút theo user email, không ảnh hưởng user khác cùng IP và GET danh sách.
    @Test
    void applyEndpointAllowsFiveRequestsPerUserThenReturns429AndIsolatesOtherUserAndGetRequests() throws Exception {
        when(userService.applyForJob(anyString(), any())).thenReturn(emptyApplicationDto());
        when(userService.getJobSeekerApplications(anyString())).thenReturn(List.of());

        String seekerA = bearer("seeker-a@example.com", "ROLE_JOB_SEEKER");
        String seekerB = bearer("seeker-b@example.com", "ROLE_JOB_SEEKER");
        String body = "{\"jobId\":1,\"coverLetter\":\"test\"}";

        for (int i = 0; i < 5; i++) {
            mockMvc.perform(post("/api/v1/users/job-applications/jobseeker")
                            .header("Authorization", seekerA)
                            .with(req -> {
                                req.setRemoteAddr("198.51.100.20");
                                return req;
                            })
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isCreated())
                    .andExpect(header().string("X-Rate-Limit-Remaining", String.valueOf(4 - i)));
        }

        mockMvc.perform(post("/api/v1/users/job-applications/jobseeker")
                        .header("Authorization", seekerA)
                        .with(req -> {
                            req.setRemoteAddr("198.51.100.20");
                            return req;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("X-Rate-Limit-Remaining", "0"))
                .andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.message").isNotEmpty());

        verify(userService, times(5)).applyForJob(anyString(), any());

        mockMvc.perform(post("/api/v1/users/job-applications/jobseeker")
                        .header("Authorization", seekerB)
                        .with(req -> {
                            req.setRemoteAddr("198.51.100.20");
                            return req;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(header().string("X-Rate-Limit-Remaining", "4"));

        mockMvc.perform(get("/api/v1/users/job-applications/jobseeker")
                        .header("Authorization", seekerA))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist("X-Rate-Limit-Remaining"));
    }

    // Kiểm tra PATCH đổi trạng thái giới hạn 5 req/phút theo Employer và cô lập Employer khác.
    @Test
    void statusUpdateEndpointAllowsFiveRequestsPerEmployerThenReturns429AndIsolatesOtherEmployer() throws Exception {
        when(jobService.updateJobApplication(any(), anyString())).thenReturn(true);

        String employerA = bearer("employer-a@example.com", "ROLE_EMPLOYER");
        String employerB = bearer("employer-b@example.com", "ROLE_EMPLOYER");
        String body = "{\"applicationId\":1,\"status\":\"IN_REVIEW\",\"notes\":\"ok\"}";

        for (int i = 0; i < 5; i++) {
            mockMvc.perform(patch("/api/v1/jobs/applications/employer")
                            .header("Authorization", employerA)
                            .with(req -> {
                                req.setRemoteAddr("198.51.100.30");
                                return req;
                            })
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isOk())
                    .andExpect(header().string("X-Rate-Limit-Remaining", String.valueOf(4 - i)));
        }

        mockMvc.perform(patch("/api/v1/jobs/applications/employer")
                        .header("Authorization", employerA)
                        .with(req -> {
                            req.setRemoteAddr("198.51.100.30");
                            return req;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("X-Rate-Limit-Remaining", "0"))
                .andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.message").isNotEmpty());

        verify(jobService, times(5)).updateJobApplication(any(), anyString());

        mockMvc.perform(patch("/api/v1/jobs/applications/employer")
                        .header("Authorization", employerB)
                        .with(req -> {
                            req.setRemoteAddr("198.51.100.30");
                            return req;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Rate-Limit-Remaining", "4"));
    }

    // Kiểm tra các route public khác không bị gắn rate limit hay header X-Rate-Limit-Remaining.
    @Test
    void unprotectedPublicRouteIsNotRateLimited() throws Exception {
        when(companyService.getAllCompanies()).thenReturn(List.of());

        for (int i = 0; i < 12; i++) {
            mockMvc.perform(get("/api/v1/companies/public"))
                    .andExpect(status().isOk())
                    .andExpect(header().doesNotExist("X-Rate-Limit-Remaining"));
        }
    }

    // Kiểm tra Caffeine cache giữ đúng giới hạn max-size khi nhận request từ nhiều IP khác nhau.
    @Test
    void bucketCacheRespectsConfiguredMaxSizeUnderManyDistinctIps() throws Exception {
        RateLimitFilter filter = new RateLimitFilter(true, 10, 5, 5, 5, 10);

        for (int i = 0; i < 20; i++) {
            MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/auth/login/public");
            request.setRemoteAddr("203.0.113." + i);
            MockHttpServletResponse response = new MockHttpServletResponse();
            filter.doFilter(request, response, (req, res) -> {});
        }

        filter.cleanUpCache();
        assertTrue(filter.estimatedCacheSize() <= 5,
                "Expected bounded cache size <= 5, got " + filter.estimatedCacheSize());
    }
}
