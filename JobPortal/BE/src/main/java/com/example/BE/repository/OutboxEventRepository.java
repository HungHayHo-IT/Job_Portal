package com.example.BE.repository;

import com.example.BE.entity.OutboxEvent;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;

public interface OutboxEventRepository extends JpaRepository<OutboxEvent, Long> {

    boolean existsByIdempotencyKey(String idempotencyKey);

    // Lấy batch sự kiện đến hạn theo index (status, next_retry_at) và giới hạn kích thước bằng Pageable.
    List<OutboxEvent> findByStatusAndNextRetryAtLessThanEqualOrderByNextRetryAtAscIdAsc(
            OutboxEvent.Status status,
            Instant now,
            Pageable pageable);

    long countByStatus(OutboxEvent.Status status);

    // Đếm gom theo status trong 1 truy vấn (dùng index status, next_retry_at) cho /api/v1/system/status/public.
    @Query("SELECT e.status, COUNT(e) FROM OutboxEvent e GROUP BY e.status")
    List<Object[]> countGroupedByStatus();

    // Chuyển PENDING -> PROCESSING nguyên tử để tránh nhiều worker xử lý trùng cùng 1 sự kiện.
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE OutboxEvent e SET e.status = :processing, e.updatedAt = :now " +
            "WHERE e.id = :id AND e.status = :pending")
    int claimForProcessing(
            @Param("id") Long id,
            @Param("pending") OutboxEvent.Status pending,
            @Param("processing") OutboxEvent.Status processing,
            @Param("now") Instant now);
}
