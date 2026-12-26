package com.example.BE.dto;

import com.example.BE.entity.ApplicationStatusHistory;

import java.time.Instant;

public record ApplicationStatusHistoryDto(
        Long id,
        Long applicationId,
        String fromStatus,
        String toStatus,
        String note,
        String changedBy,
        Instant createdAt
) {

    // Truyền thẳng applicationId để tránh chạm vào proxy lazy của quan hệ application.
    public static ApplicationStatusHistoryDto from(ApplicationStatusHistory history, Long applicationId) {
        return new ApplicationStatusHistoryDto(
                history.getId(),
                applicationId,
                history.getFromStatus(),
                history.getToStatus(),
                history.getNote(),
                history.getChangedBy(),
                history.getCreatedAt()
        );
    }
}
