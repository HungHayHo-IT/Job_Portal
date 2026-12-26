package com.example.BE.security;

import com.example.BE.auth.AuthController;
import com.example.BE.company.controller.CompanyController;
import com.example.BE.company.service.ICompanyService;
import com.example.BE.contact.controller.ContactController;
import com.example.BE.contact.service.IContactService;
import com.example.BE.dto.JobDto;
import com.example.BE.dto.ProfileDto;
import com.example.BE.dto.UserDto;
import com.example.BE.entity.JobPortalUser;
import com.example.BE.entity.Role;
import com.example.BE.job.controller.JobController;
import com.example.BE.job.service.IJobService;
import com.example.BE.repository.JobPortalUserRepository;
import com.example.BE.repository.RoleRepository;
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
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Chạy tầng web với cấu hình JobPortalSecurityConfig thật nhưng mock toàn bộ service/repository để test phân quyền không cần DB.
@WebMvcTest(controllers = {
        AuthController.class,
        CompanyController.class,
        ContactController.class,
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
        "app.cors.max-age=3600"
})
class SecurityAuthorizationTest {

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
    private IContactService contactService;

    @MockBean
    private IJobService jobService;

    @MockBean
    private IUserService userService;

    // Ký JWT HS256 thật giống production để đi qua đúng logic xác thực trong JwtTokenValidatorFilter.
    private String createToken(String email, String role, long offsetMillis) {
        SecretKey key = Keys.hmacShaKeyFor(TEST_SECRET.getBytes(StandardCharsets.UTF_8));
        Date now = new Date();
        return Jwts.builder()
                .claim("email", email)
                .claim("roles", role)
                .issuedAt(now)
                .expiration(new Date(now.getTime() + offsetMillis))
                .signWith(key)
                .compact();
    }

    private String bearer(String email, String role) {
        return "Bearer " + createToken(email, role, ONE_HOUR_MS);
    }

    private ProfileDto emptyProfile() {
        return new ProfileDto(1L, 1L, "Dev", "HCMC", "Junior", "Bio", null,
                null, null, null, null, null, null, null, null);
    }

    private JobDto emptyJob() {
        return new JobDto(1L, "Java Dev", 1L, "Acme", null, "HCMC", "Full-time", "Permanent",
                "IT", "Junior", null, null, "USD", "MONTHLY", "Desc", null, null,
                null, null, 0, false, false, false, "CLOSED");
    }

    private UserDto emptyUser() {
        UserDto dto = new UserDto();
        dto.setUserId(1L);
        dto.setEmail("test@example.com");
        return dto;
    }

    // 1. Endpoint công khai: truy cập không cần token hoặc CSRF, và bỏ qua header Authorization lỗi.
    @Test
    void publicGetCompaniesReturns200WithoutAuth() throws Exception {
        when(companyService.getAllCompanies()).thenReturn(List.of());

        mockMvc.perform(get("/api/v1/companies/public"))
                .andExpect(status().isOk());
    }

    @Test
    void publicPostContactsReturns201WithoutCsrfOrAuth() throws Exception {
        when(contactService.saveContact(any())).thenReturn(true);

        mockMvc.perform(post("/api/v1/contacts/public")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"visitor@example.com","name":"Alice Visitor","subject":"Hello Support","message":"Testing public contact endpoint","userType":"Job Seeker"}
                                """))
                .andExpect(status().isCreated());
    }

    @Test
    void publicEndpointSkipsJwtFilterEvenWithBadAuthHeader() throws Exception {
        when(companyService.getAllCompanies()).thenReturn(List.of());

        mockMvc.perform(get("/api/v1/companies/public")
                        .header("Authorization", "BadHeader"))
                .andExpect(status().isOk());
    }

    @Test
    void publicLoginReturnsExpectedJsonContract() throws Exception {
        Role role = new Role();
        role.setName("ROLE_JOB_SEEKER");
        JobPortalUser user = new JobPortalUser();
        user.setId(1L);
        user.setName("John Doe");
        user.setEmail("john@gmail.com");
        user.setRole(role);
        UsernamePasswordAuthenticationToken authenticated =
                new UsernamePasswordAuthenticationToken(user, null, List.of());
        when(authenticationProvider.supports(UsernamePasswordAuthenticationToken.class)).thenReturn(true);
        when(authenticationProvider.authenticate(any())).thenReturn(authenticated);
        when(jwtUtil.generateJwtToken(authenticated)).thenReturn("signed-jwt-token");

        mockMvc.perform(post("/api/v1/auth/login/public")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"john@gmail.com\",\"password\":\"secret\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("OK"))
                .andExpect(jsonPath("$.userDto.email").value("john@gmail.com"))
                .andExpect(jsonPath("$.userDto.role").value("ROLE_JOB_SEEKER"))
                .andExpect(jsonPath("$.jwt").value("signed-jwt-token"));
    }

    // 2. Chưa gửi token vào route bảo vệ -> phải trả 401.
    @Test
    void unauthenticatedRequestsReturn401() throws Exception {
        mockMvc.perform(get("/api/v1/companies/admin"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/users/search/admin").param("email", "test@example.com"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(patch("/api/v1/users/1/role/employer/admin"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(patch("/api/v1/jobs/1/status/employer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"CLOSED\"}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/users/profile/jobseeker"))
                .andExpect(status().isUnauthorized());
    }

    // 3. Header Authorization sai định dạng, thiếu token, token hỏng hoặc hết hạn -> trả 401 JSON sạch (không lỗi 500).
    @Test
    void shortNonBearerHeaderReturnsClean401Json() throws Exception {
        mockMvc.perform(get("/api/v1/companies/admin")
                        .header("Authorization", "abc"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").exists());
    }

    @Test
    void basicAuthHeaderReturnsClean401Json() throws Exception {
        mockMvc.perform(get("/api/v1/companies/admin")
                        .header("Authorization", "Basic dXNlcjpwYXNz"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").exists());
    }

    @Test
    void blankBearerTokenReturnsClean401Json() throws Exception {
        mockMvc.perform(get("/api/v1/companies/admin")
                        .header("Authorization", "Bearer "))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").exists());
    }

    @Test
    void malformedBearerTokenReturnsClean401Json() throws Exception {
        mockMvc.perform(get("/api/v1/companies/admin")
                        .header("Authorization", "Bearer not.a.valid.jwt"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").exists());
    }

    @Test
    void expiredBearerTokenReturnsClean401Json() throws Exception {
        String expired = "Bearer " + createToken("user@example.com", "ROLE_ADMIN", -60_000L);

        mockMvc.perform(get("/api/v1/companies/admin")
                        .header("Authorization", expired))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").exists());
    }

    // 4. Ma trận quyền ROLE_JOB_SEEKER kèm kiểm tra không tạo HttpSession (stateless).
    @Test
    void jobSeekerCanAccessOwnProfileStatelesslyAndSaveJobWithoutCsrf() throws Exception {
        when(userService.getProfile("seeker@example.com")).thenReturn(emptyProfile());
        when(userService.saveJob("seeker@example.com", 1L)).thenReturn(emptyJob());

        MvcResult profileResult = mockMvc.perform(get("/api/v1/users/profile/jobseeker")
                        .header("Authorization", bearer("seeker@example.com", "ROLE_JOB_SEEKER")))
                .andExpect(status().isOk())
                .andReturn();
        assertNull(profileResult.getRequest().getSession(false));

        mockMvc.perform(post("/api/v1/users/saved-jobs/1/jobseeker")
                        .header("Authorization", bearer("seeker@example.com", "ROLE_JOB_SEEKER")))
                .andExpect(status().isCreated());
    }

    @Test
    void jobSeekerIsForbiddenOnAdminAndEmployerPaths() throws Exception {
        String auth = bearer("seeker@example.com", "ROLE_JOB_SEEKER");

        mockMvc.perform(get("/api/v1/companies/admin").header("Authorization", auth))
                .andExpect(status().isForbidden());
        mockMvc.perform(put("/api/v1/companies/1/admin")
                        .header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/v1/companies/1/admin").header("Authorization", auth))
                .andExpect(status().isForbidden());
        mockMvc.perform(patch("/api/v1/contacts/1/status/admin").header("Authorization", auth))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/users/search/admin")
                        .param("email", "victim@example.com")
                        .header("Authorization", auth))
                .andExpect(status().isForbidden());
        mockMvc.perform(patch("/api/v1/users/1/role/employer/admin").header("Authorization", auth))
                .andExpect(status().isForbidden());
        mockMvc.perform(patch("/api/v1/users/1/company/2/admin").header("Authorization", auth))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/jobs/employer").header("Authorization", auth))
                .andExpect(status().isForbidden());
        mockMvc.perform(patch("/api/v1/jobs/1/status/employer")
                        .header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"CLOSED\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/jobs/applications/1/employer").header("Authorization", auth))
                .andExpect(status().isForbidden());
        mockMvc.perform(patch("/api/v1/jobs/applications/employer")
                        .header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden());
    }

    // 5. Ma trận quyền ROLE_EMPLOYER: gọi được route employer không cần CSRF, bị chặn 403 trên admin/jobseeker.
    @Test
    void employerCanAccessEmployerPathsWithoutCsrf() throws Exception {
        String auth = bearer("employer@example.com", "ROLE_EMPLOYER");
        when(jobService.getEmployerJobs("employer@example.com")).thenReturn(List.of());
        when(jobService.updateJobStatus(1L, "CLOSED", "employer@example.com")).thenReturn(emptyJob());

        mockMvc.perform(get("/api/v1/jobs/employer").header("Authorization", auth))
                .andExpect(status().isOk());
        mockMvc.perform(patch("/api/v1/jobs/1/status/employer")
                        .header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"CLOSED\"}"))
                .andExpect(status().isOk());
    }

    @Test
    void employerIsForbiddenOnAdminAndJobSeekerPaths() throws Exception {
        String auth = bearer("employer@example.com", "ROLE_EMPLOYER");

        mockMvc.perform(get("/api/v1/users/search/admin")
                        .param("email", "a@b.com")
                        .header("Authorization", auth))
                .andExpect(status().isForbidden());
        mockMvc.perform(patch("/api/v1/users/1/role/employer/admin").header("Authorization", auth))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/users/profile/jobseeker").header("Authorization", auth))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/v1/users/job-applications/1/jobseeker").header("Authorization", auth))
                .andExpect(status().isForbidden());
    }

    @Test
    void employerGets403WhenServiceRejectsCrossCompanyAccess() throws Exception {
        String auth = bearer("employer@example.com", "ROLE_EMPLOYER");
        when(jobService.getApplicationsByJobForEmployer(20L, "employer@example.com"))
                .thenThrow(new AccessDeniedException("You do not have permission to view applications for this job"));
        when(jobService.updateJobApplication(any(), eq("employer@example.com")))
                .thenThrow(new AccessDeniedException("You do not have permission to update this job application"));

        mockMvc.perform(get("/api/v1/jobs/applications/20/employer").header("Authorization", auth))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.detail").exists())
                .andExpect(jsonPath("$.message").exists());
        mockMvc.perform(patch("/api/v1/jobs/applications/employer")
                        .header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"applicationId\":200,\"status\":\"REJECTED\",\"notes\":\"x\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.detail").exists())
                .andExpect(jsonPath("$.message").exists());
    }

    // 6. Ma trận quyền ROLE_ADMIN: gọi được cả route admin có path variable, bị chặn 403 trên employer/jobseeker.
    @Test
    void adminCanAccessAdminPathsWithoutCsrf() throws Exception {
        String auth = bearer("admin@example.com", "ROLE_ADMIN");
        when(companyService.getAllCompaniesForAdmin()).thenReturn(List.of());
        when(userService.searchUserByEmail("test@example.com")).thenReturn(Optional.of(emptyUser()));
        when(userService.elevateToEmployer(1L)).thenReturn(emptyUser());
        when(userService.assignCompanyToEmployer(1L, 2L)).thenReturn(emptyUser());
        when(contactService.closeContactMsg(1L, "CLOSED")).thenReturn(true);

        mockMvc.perform(get("/api/v1/companies/admin").header("Authorization", auth))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/users/search/admin")
                        .param("email", "test@example.com")
                        .header("Authorization", auth))
                .andExpect(status().isOk());
        mockMvc.perform(patch("/api/v1/users/1/role/employer/admin").header("Authorization", auth))
                .andExpect(status().isOk());
        mockMvc.perform(patch("/api/v1/users/1/company/2/admin").header("Authorization", auth))
                .andExpect(status().isOk());
        mockMvc.perform(delete("/api/v1/companies/1/admin").header("Authorization", auth))
                .andExpect(status().isOk());
        mockMvc.perform(patch("/api/v1/contacts/1/status/admin").header("Authorization", auth))
                .andExpect(status().isOk());
    }

    @Test
    void adminIsForbiddenOnEmployerAndJobSeekerPaths() throws Exception {
        String auth = bearer("admin@example.com", "ROLE_ADMIN");

        mockMvc.perform(get("/api/v1/jobs/employer").header("Authorization", auth))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/users/profile/jobseeker").header("Authorization", auth))
                .andExpect(status().isForbidden());
    }
}
