package com.example.BE.outbox;

import com.example.BE.entity.OutboxEvent;
import com.example.BE.outbox.EmailSender.EmailMessage;
import com.example.BE.outbox.OutboxService.ApplicationEmailPayload;
import com.example.BE.repository.OutboxEventRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

// Worker nền đọc các sự kiện outbox đến hạn theo batch nhỏ và gọi EmailSender ngoài DB transaction.
@Slf4j
@Component
public class OutboxRelayWorker {

    private static final int MAX_BATCH_SIZE = 10;
    private static final int MAX_ERROR_LENGTH = 500;

    private final OutboxEventRepository outboxEventRepository;
    private final EmailSender emailSender;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;
    private final int batchSize;
    private final int maxAttempts;
    private final long baseBackoffSeconds;

    public OutboxRelayWorker(
            OutboxEventRepository outboxEventRepository,
            EmailSender emailSender,
            ObjectMapper objectMapper,
            PlatformTransactionManager transactionManager,
            @Value("${outbox.relay.batch-size:10}") int batchSize,
            @Value("${outbox.relay.max-attempts:5}") int maxAttempts,
            @Value("${outbox.relay.base-backoff-seconds:30}") long baseBackoffSeconds
    ) {
        this.outboxEventRepository = outboxEventRepository;
        this.emailSender = emailSender;
        this.objectMapper = objectMapper;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        // Giới hạn batch tối đa 10 để giữ ổn định RAM và connection pool trên gói 512MB.
        this.batchSize = Math.max(1, Math.min(batchSize, MAX_BATCH_SIZE));
        this.maxAttempts = Math.max(1, maxAttempts);
        this.baseBackoffSeconds = Math.max(1L, baseBackoffSeconds);
    }

    @Scheduled(fixedDelayString = "${outbox.relay.fixed-delay-ms:10000}")
    public void pollAndRelay() {
        processPendingEvents();
    }

    public int processPendingEvents() {
        Instant now = Instant.now();
        List<OutboxEvent> dueEvents = outboxEventRepository
                .findByStatusAndNextRetryAtLessThanEqualOrderByNextRetryAtAscIdAsc(
                        OutboxEvent.Status.PENDING,
                        now,
                        PageRequest.of(0, batchSize)
                );
        int processed = 0;
        for (OutboxEvent candidate : dueEvents) {
            // shortcut: chua co co che tu thu hoi dong ket PROCESSING khi JVM crash giua chung; nang cap them timeout reclaim neu chay nhieu replica.
            Boolean claimed = transactionTemplate.execute(status ->
                    outboxEventRepository.claimForProcessing(
                            candidate.getId(),
                            OutboxEvent.Status.PENDING,
                            OutboxEvent.Status.PROCESSING,
                            Instant.now()
                    ) > 0
            );
            if (!Boolean.TRUE.equals(claimed)) {
                continue;
            }
            processed++;
            dispatchSingleEvent(candidate.getId(), candidate.getEventType(), candidate.getPayloadJson());
        }
        return processed;
    }

    private void dispatchSingleEvent(Long eventId, String eventType, String payloadJson) {
        try {
            ApplicationEmailPayload payload = objectMapper.readValue(payloadJson, ApplicationEmailPayload.class);
            EmailMessage message = buildEmailMessage(eventId, eventType, payload);
            // Gọi HTTP gửi email bên ngoài DB transaction để không giữ lock/connection khi Brevo phản hồi chậm.
            emailSender.send(message);
            markSent(eventId);
        } catch (Exception ex) {
            markFailure(eventId, ex);
        }
    }

    private void markSent(Long eventId) {
        transactionTemplate.executeWithoutResult(status -> outboxEventRepository.findById(eventId).ifPresent(event -> {
            event.setStatus(OutboxEvent.Status.SENT);
            event.setLastError(null);
            event.setUpdatedAt(Instant.now());
            outboxEventRepository.save(event);
        }));
    }

    private void markFailure(Long eventId, Exception ex) {
        String errorSummary = sanitizeError(ex);
        transactionTemplate.executeWithoutResult(status -> outboxEventRepository.findById(eventId).ifPresent(event -> {
            int nextAttempts = event.getAttempts() + 1;
            event.setAttempts(nextAttempts);
            event.setLastError(errorSummary);
            event.setUpdatedAt(Instant.now());
            if (nextAttempts >= maxAttempts) {
                event.setStatus(OutboxEvent.Status.FAILED);
                log.error("Outbox eventId={} chuyen sang FAILED sau {} lan thu: {}", eventId, nextAttempts, errorSummary);
            } else {
                long delaySeconds = computeBackoffSeconds(nextAttempts);
                event.setStatus(OutboxEvent.Status.PENDING);
                event.setNextRetryAt(Instant.now().truncatedTo(ChronoUnit.SECONDS).plusSeconds(delaySeconds));
                log.warn("Outbox eventId={} loi lan {}/{}, thu lai sau {} giay: {}",
                        eventId, nextAttempts, maxAttempts, delaySeconds, errorSummary);
            }
            outboxEventRepository.save(event);
        }));
    }

    private long computeBackoffSeconds(int attempt) {
        int exponent = Math.min(Math.max(attempt - 1, 0), 10);
        return baseBackoffSeconds * (1L << exponent);
    }

    private EmailMessage buildEmailMessage(Long eventId, String eventType, ApplicationEmailPayload payload) {
        String jobTitle = safeText(payload.jobTitle(), "Job application");
        String companyName = safeText(payload.companyName(), "Job Portal");
        String recipientName = safeText(payload.recipientName(), payload.recipientEmail());
        String noteLine = (payload.note() != null && !payload.note().isBlank())
                ? "\nNote: " + payload.note().trim()
                : "";

        if (OutboxService.EVENT_APPLICATION_SUBMITTED.equals(eventType)) {
            String subject = "[Job Portal] Da tiep nhan don ung tuyen - " + jobTitle;
            String body = "Chao " + recipientName + ",\n\n"
                    + "Don ung tuyen cua ban cho vi tri " + jobTitle + " tai " + companyName
                    + " da duoc ghi nhan voi trang thai " + safeText(payload.toStatus(), "PENDING") + "."
                    + noteLine + "\n\nJob Portal";
            return new EmailMessage(eventId, eventType, payload.recipientEmail(), recipientName, subject, body);
        }

        String subject = "[Job Portal] Cap nhat trang thai don ung tuyen - " + jobTitle;
        String body = "Chao " + recipientName + ",\n\n"
                + "Trang thai don ung tuyen cho vi tri " + jobTitle + " tai " + companyName
                + " da chuyen tu " + safeText(payload.fromStatus(), "N/A")
                + " sang " + safeText(payload.toStatus(), "UPDATED") + "."
                + noteLine + "\n\nJob Portal";
        return new EmailMessage(eventId, eventType, payload.recipientEmail(), recipientName, subject, body);
    }

    private String safeText(String value, String fallback) {
        return (value == null || value.isBlank()) ? fallback : value.trim();
    }

    private String sanitizeError(Exception ex) {
        String raw = ex.getMessage();
        String base = (raw == null || raw.isBlank()) ? ex.getClass().getSimpleName() : raw.trim();
        return base.length() > MAX_ERROR_LENGTH ? base.substring(0, MAX_ERROR_LENGTH) : base;
    }
}
