package com.example.BE.repository;

import com.example.BE.entity.OutboxEvent;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;

public interface OutboxEventRepository extends JpaRepository<OutboxEvent, Long> {

    boolean existsByIdempotencyKey(String idempotencyKey);

    // Lấy batch sự kiện đến hạn theo index (status, next_retry_at) và giới hạn kích thước bằng Pageable.
    List<OutboxEvent> findByStatusAndNextRetryAtLessThanEqualOrderByNextRetryAtAscIdAsc(
            OutboxEvent.Status status,
            Instant now,
            Pageable pageable
    );

    long countByStatus(OutboxEvent.Status status);
}
