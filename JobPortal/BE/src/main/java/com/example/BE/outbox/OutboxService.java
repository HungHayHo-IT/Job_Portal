package com.example.BE.outbox;

import com.example.BE.constants.ApplicationConstants;
import com.example.BE.entity.ApplicationStatusHistory;
import com.example.BE.entity.JobApplication;
import com.example.BE.entity.OutboxEvent;
import com.example.BE.repository.ApplicationStatusHistoryRepository;
import com.example.BE.repository.OutboxEventRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

// Ghi đồng thời lịch sử trạng thái và sự kiện outbox trong cùng transaction với thao tác nghiệp vụ.
@Service
@RequiredArgsConstructor
public class OutboxService {

    public static final String EVENT_APPLICATION_SUBMITTED = "APPLICATION_SUBMITTED";
    public static final String EVENT_APPLICATION_STATUS_UPDATED = "APPLICATION_STATUS_UPDATED";

    private final ApplicationStatusHistoryRepository statusHistoryRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final ObjectMapper objectMapper;

    public record ApplicationEmailPayload(
            Long applicationId,
            String eventType,
            String recipientEmail,
            String recipientName,
            String jobTitle,
            String companyName,
            String fromStatus,
            String toStatus,
            String note
    ) {
    }

    // Propagation.MANDATORY bắt buộc caller phải mở transaction trước để đảm bảo rollback cả 3 bảng nếu có lỗi.
    @Transactional(propagation = Propagation.MANDATORY)
    public void recordApplicationSubmitted(JobApplication application) {
        String applicantEmail = application.getUser().getEmail();
        ApplicationStatusHistory history = new ApplicationStatusHistory();
        history.setApplication(application);
        history.setFromStatus(null);
        history.setToStatus(ApplicationConstants.PENDING);
        history.setNote("Application submitted");
        history.setChangedBy(applicantEmail);
        history.setCreatedAt(application.getAppliedAt() != null ? application.getAppliedAt() : Instant.now());
        statusHistoryRepository.save(history);

        String idempotencyKey = EVENT_APPLICATION_SUBMITTED + ":" + application.getId();
        ApplicationEmailPayload payload = buildPayload(
                application,
                EVENT_APPLICATION_SUBMITTED,
                null,
                ApplicationConstants.PENDING,
                "Application submitted"
        );
        saveOutboxEvent(EVENT_APPLICATION_SUBMITTED, application.getId(), idempotencyKey, payload);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void recordStatusUpdated(
            JobApplication application,
            String fromStatus,
            String toStatus,
            String note,
            String changedBy
    ) {
        ApplicationStatusHistory history = new ApplicationStatusHistory();
        history.setApplication(application);
        history.setFromStatus(fromStatus);
        history.setToStatus(toStatus);
        history.setNote(note);
        history.setChangedBy(changedBy);
        history.setCreatedAt(Instant.now());
        ApplicationStatusHistory savedHistory = statusHistoryRepository.save(history);

        // Dùng historyId trong idempotency_key để mỗi lần đổi trạng thái sinh đúng 1 sự kiện duy nhất.
        String idempotencyKey = EVENT_APPLICATION_STATUS_UPDATED + ":" + application.getId() + ":" + savedHistory.getId();
        ApplicationEmailPayload payload = buildPayload(
                application,
                EVENT_APPLICATION_STATUS_UPDATED,
                fromStatus,
                toStatus,
                note
        );
        saveOutboxEvent(EVENT_APPLICATION_STATUS_UPDATED, application.getId(), idempotencyKey, payload);
    }

    private ApplicationEmailPayload buildPayload(
            JobApplication application,
            String eventType,
            String fromStatus,
            String toStatus,
            String note
    ) {
        String companyName = (application.getJob() != null && application.getJob().getCompany() != null)
                ? application.getJob().getCompany().getName()
                : "";
        String jobTitle = application.getJob() != null ? application.getJob().getTitle() : "";
        return new ApplicationEmailPayload(
                application.getId(),
                eventType,
                application.getUser().getEmail(),
                application.getUser().getName(),
                jobTitle,
                companyName,
                fromStatus,
                toStatus,
                note
        );
    }

    private void saveOutboxEvent(
            String eventType,
            Long aggregateId,
            String idempotencyKey,
            ApplicationEmailPayload payload
    ) {
        OutboxEvent event = new OutboxEvent();
        event.setEventType(eventType);
        event.setAggregateId(aggregateId);
        event.setIdempotencyKey(idempotencyKey);
        event.setPayloadJson(toJson(payload));
        event.setStatus(OutboxEvent.Status.PENDING);
        event.setAttempts(0);
        // Cắt về đầu giây để MySQL TIMESTAMP (precision 0) không làm tròn lên sang giây sau khiến worker bỏ sót event mới.
        event.setNextRetryAt(Instant.now().truncatedTo(ChronoUnit.SECONDS));
        outboxEventRepository.save(event);
    }

    private String toJson(ApplicationEmailPayload payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize outbox payload", ex);
        }
    }
}
