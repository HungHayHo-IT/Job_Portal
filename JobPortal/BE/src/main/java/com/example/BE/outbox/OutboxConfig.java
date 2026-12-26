package com.example.BE.outbox;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.web.client.RestClient;

import java.time.Duration;

@Slf4j
@Configuration
public class OutboxConfig {

    // Tách @EnableScheduling vào config có điều kiện để test tắt được polling nền qua outbox.relay.enabled=false.
    @Configuration
    @EnableScheduling
    @ConditionalOnProperty(name = "outbox.relay.enabled", havingValue = "true", matchIfMissing = true)
    static class OutboxSchedulingConfig {
    }

    @Bean
    public EmailSender emailSender(
            RestClient.Builder restClientBuilder,
            @Value("${brevo.api.url:https://api.brevo.com/v3/smtp/email}") String apiUrl,
            @Value("${brevo.api.key:}") String apiKey,
            @Value("${brevo.sender.email:}") String senderEmail,
            @Value("${brevo.sender.name:Job Portal}") String senderName
    ) {
        boolean hasKey = apiKey != null && !apiKey.isBlank();
        boolean hasSender = senderEmail != null && !senderEmail.isBlank();
        if (hasKey && hasSender) {
            log.info("Khoi tao BrevoEmailSender cho outbox relay");
            SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
            requestFactory.setConnectTimeout(Duration.ofSeconds(5));
            requestFactory.setReadTimeout(Duration.ofSeconds(10));
            return new BrevoEmailSender(
                    restClientBuilder.requestFactory(requestFactory),
                    apiUrl,
                    apiKey,
                    senderEmail,
                    senderName
            );
        }
        if (hasKey) {
            log.warn("Co BREVO_API_KEY nhung thieu BREVO_SENDER_EMAIL, chuyen sang NoOpLogEmailSender");
        } else {
            log.info("Khong co BREVO_API_KEY, chuyen sang NoOpLogEmailSender");
        }
        return new NoOpLogEmailSender();
    }
}
