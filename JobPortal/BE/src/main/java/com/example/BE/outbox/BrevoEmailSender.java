package com.example.BE.outbox;

import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.util.List;
import java.util.Map;

// Gửi email thật qua Brevo REST API v3 bằng Spring RestClient, không ghi API key ra log hoặc thông điệp lỗi.
public class BrevoEmailSender implements EmailSender {

    private final RestClient restClient;
    private final String apiUrl;
    private final String apiKey;
    private final String senderEmail;
    private final String senderName;

    public BrevoEmailSender(
            RestClient.Builder restClientBuilder,
            String apiUrl,
            String apiKey,
            String senderEmail,
            String senderName
    ) {
        // Giữ nguyên RequestFactory từ builder để OutboxConfig gắn timeout và test gắn MockRestServiceServer được.
        this.restClient = restClientBuilder.build();
        this.apiUrl = apiUrl;
        this.apiKey = apiKey;
        this.senderEmail = senderEmail;
        this.senderName = (senderName == null || senderName.isBlank()) ? "Job Portal" : senderName;
    }

    @Override
    public void send(EmailMessage message) {
        if (message.toEmail() == null || message.toEmail().isBlank()) {
            throw new IllegalStateException("Recipient email is missing for outbox event " + message.eventId());
        }
        String safeRecipientName = (message.toName() == null || message.toName().isBlank())
                ? message.toEmail()
                : message.toName();
        Map<String, Object> payload = Map.of(
                "sender", Map.of("name", senderName, "email", senderEmail),
                "to", List.of(Map.of("email", message.toEmail(), "name", safeRecipientName)),
                "subject", message.subject(),
                "textContent", message.textContent()
        );
        try {
            restClient.post()
                    .uri(apiUrl)
                    .header("api-key", apiKey)
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(payload)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientResponseException ex) {
            // Chỉ giữ mã HTTP để tránh rò rỉ header/response nhạy cảm vào last_error hoặc log.
            throw new IllegalStateException("Brevo API error: HTTP " + ex.getStatusCode().value());
        } catch (RestClientException ex) {
            throw new IllegalStateException("Brevo API connection error: " + ex.getClass().getSimpleName());
        }
    }
}
