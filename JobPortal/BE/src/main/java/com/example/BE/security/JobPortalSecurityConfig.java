package com.example.BE.security;

import com.example.BE.logging.CorrelationIdFilter;
import com.example.BE.security.filter.JwtTokenValidatorFilter;
import com.example.BE.security.filter.RateLimitFilter;
import com.example.BE.security.util.CorsProperties;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.env.Environment;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;

@Configuration
@EnableWebSecurity
@RequiredArgsConstructor
public class JobPortalSecurityConfig {

    private final CorsProperties corsProperties;
    private final Environment environment;

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity httpSecurity) throws Exception {
        httpSecurity
                // Stateless Bearer JWT API does not rely on session cookies for authentication.
                // Tắt CSRF và không tạo HttpSession (STATELESS) vì auth đi qua header Authorization: Bearer, tránh lỗi cookie cross-domain Vercel <-> Render.
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .cors(corsConfig -> corsConfig.configurationSource(corsConfigurationSource()))
                .authorizeHttpRequests(requests -> {
                    // Cho phép internal error dispatch đi qua để không biến lỗi 404/500 thành 401 giả.
                    requests.dispatcherTypeMatchers(DispatcherType.ERROR).permitAll();
                    // Thứ tự bắt buộc: rule cụ thể (public -> theo từng role) phải đứng trước rule rộng /api/**.
                    PathConfig.publicPath().forEach(path -> requests.requestMatchers(path).permitAll());
                    PathConfig.adminPaths().forEach(path -> requests.requestMatchers(path).hasRole("ADMIN"));
                    PathConfig.employerPaths().forEach(path -> requests.requestMatchers(path).hasRole("EMPLOYER"));
                    PathConfig.jobseekerPaths().forEach(path -> requests.requestMatchers(path).hasRole("JOB_SEEKER"));
                    PathConfig.securePath().forEach(path -> requests.requestMatchers(path).authenticated());
                    requests.anyRequest().authenticated();
                })
                // Gắn JWT filter trước bước kiểm tra xác thực mặc định của Spring.
                .addFilterBefore(new JwtTokenValidatorFilter(PathConfig.publicPath(), environment),
                        BasicAuthenticationFilter.class)
                // Chạy sau JwtTokenValidatorFilter để lấy được email user đã xác thực cho route apply/đổi trạng thái, đồng thời vẫn chặn IP ở /api/v1/auth/**.
                .addFilterAfter(new RateLimitFilter(environment), JwtTokenValidatorFilter.class)
                .exceptionHandling(exception -> exception
                        // 403: đã đăng nhập nhưng không đủ quyền (sai role).
                        .accessDeniedHandler((request, response, accessDeniedException) -> {
                            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
                            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                            response.getWriter().write(
                                    "{\"error\": \"Access Denied\", \"message\": \"You don't have permission to access this resource\"}");
                        })
                        // 401: chưa đăng nhập hoặc thiếu thông tin xác thực.
                        .authenticationEntryPoint((request, response, authException) -> {
                            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                            response.getWriter().write(
                                    "{\"error\": \"Unauthorized\", \"message\": \"Authentication is required to access this resource\"}");
                        }))
                // Tắt formLogin và httpBasic vì hệ thống chỉ đăng nhập qua /api/v1/auth/login/public + JWT.
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable);

        return httpSecurity.build();
    }

    // Chạy trước Spring Security (-100) để mọi response (kể cả 401/403/429) đều có X-Request-Id và MDC requestId.
    @Bean
    public FilterRegistrationBean<CorrelationIdFilter> correlationIdFilterRegistration() {
        FilterRegistrationBean<CorrelationIdFilter> registration = new FilterRegistrationBean<>(
                new CorrelationIdFilter());
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 1);
        registration.addUrlPatterns("/*");
        return registration;
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(corsProperties.getAllowedOrigins());
        config.setAllowedMethods(corsProperties.getAllowedMethods());
        config.setAllowedHeaders(corsProperties.getAllowedHeaders());
        config.setExposedHeaders(List.of(
                CorrelationIdFilter.REQUEST_ID_HEADER,
                "X-Rate-Limit-Remaining",
                "Retry-After"));
        config.setAllowCredentials(corsProperties.getAllowCredentials());
        config.setMaxAge(corsProperties.getMaxAge());

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationProvider authenticationProvider) {
        return new ProviderManager(authenticationProvider);
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
