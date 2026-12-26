package com.example.BE.audit;

import org.springframework.context.annotation.Configuration;
import org.springframework.data.domain.AuditorAware;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;

import java.util.Optional;

// Tách @EnableJpaAuditing sang đây (thay vì BeApplication) để @WebMvcTest chạy được mà không cần khởi tạo JPA/DB.
@Configuration("auditorAwareImpl")
@EnableJpaAuditing(auditorAwareRef = "auditorAwareImpl")
public class AuditorAwareImpl implements AuditorAware<String> {
    @Override
    public Optional<String> getCurrentAuditor() {
        return Optional.of("Anonymous user");
    }
}
