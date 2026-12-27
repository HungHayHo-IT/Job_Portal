package com.example.BE.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

@Configuration
public class PathConfig {

    protected PathConfig() {
    }

    // Route mở không cần JWT; bắt buộc có dấu '/' đầu dòng để AntPathMatcher trong JwtTokenValidatorFilter khớp đúng.
    // Actuator chỉ mở health và info để tránh lộ endpoint nội bộ.
    @Bean(name = "publicPaths")
    public static List<String> publicPath() {
        return List.of(
                "/api/v1/companies/public",
                "/api/v1/jobs/public",
                "/api/v1/jobs/{id}/public",
                "/api/v1/auth/register/public",
                "/api/v1/auth/login/public",
                "/api/v1/contacts/public",
                "/api/v1/system/status/public",
                "/swagger-ui/**",
                "/v3/api-docs/**",
                "/swagger-ui.html",
                "/webjars/**",
                "/actuator/health",
                "/actuator/health/**",
                "/actuator/info");
    }

    // Rule dự phòng: mọi API /api/** còn lại chưa khớp rule riêng đều bắt buộc đăng nhập.
    @Bean
    public static List<String> securePath() {
        return List.of(
                "/api/**");
    }

    // Route chỉ dành cho EMPLOYER; dùng {jobId} (không phải ${jobId}) để Spring Security khớp đúng path variable.
    @Bean(name = "employerPaths")
    public static List<String> employerPaths() {
        return List.of(
                "/api/v1/jobs/employer",
                "/api/v1/jobs/{jobId}/status/employer",
                "/api/v1/jobs/applications/{jobId}/employer",
                "/api/v1/jobs/applications/{applicationId}/timeline/employer",
                "/api/v1/jobs/applications/employer");
    }

    // Route chỉ dành cho JOB_SEEKER; dùng {jobId} để khớp đúng path variable và bỏ các path trùng lặp.
    @Bean(name = "jobseekerPaths")
    public static List<String> jobseekerPaths() {
        return List.of(
                "/api/v1/users/profile/jobseeker",
                "/api/v1/users/profile/picture/jobseeker",
                "/api/v1/users/profile/resume/jobseeker",
                "/api/v1/users/saved-jobs/jobseeker",
                "/api/v1/users/saved-jobs/{jobId}/jobseeker",
                "/api/v1/users/job-applications/jobseeker",
                "/api/v1/users/job-applications/{applicationId}/timeline/jobseeker",
                "/api/v1/users/job-applications/{jobId}/jobseeker");
    }

    // Route chỉ dành cho ADMIN; dùng {id}/{userId}/{companyId} chuẩn Spring và khóa thêm endpoint tìm user theo email.
    @Bean(name = "adminPaths")
    public static List<String> adminPaths() {
        return List.of(
                "/api/v1/companies/admin",
                "/api/v1/companies/{id}/admin",
                "/api/v1/contacts/{id}/status/admin",
                "/api/v1/contacts/page/admin",
                "/api/v1/contacts/sort/admin",
                "/api/v1/contacts/admin",
                "/api/v1/users/search/admin",
                "/api/v1/users/{userId}/role/employer/admin",
                "/api/v1/users/{userId}/company/{companyId}/admin");
    }
}
