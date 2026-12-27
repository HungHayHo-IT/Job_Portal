-- Tạo bảng lịch sử trạng thái đơn ứng tuyển và bảng transactional outbox (Task 10).
CREATE TABLE IF NOT EXISTS application_status_history (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    application_id BIGINT NOT NULL,
    from_status VARCHAR(50) NULL,
    to_status VARCHAR(50) NOT NULL,
    note TEXT NULL,
    changed_by VARCHAR(100) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    -- Dùng ON DELETE CASCADE để khi ứng viên rút đơn (xóa job_applications) không bị lỗi khóa ngoại.
    CONSTRAINT fk_status_history_application
        FOREIGN KEY (application_id) REFERENCES job_applications(id) ON DELETE CASCADE
);

-- Index phục vụ truy vấn timeline theo đơn ứng tuyển và sắp xếp theo thời gian tạo.
CREATE INDEX idx_status_history_application_created
    ON application_status_history (application_id, created_at);

CREATE TABLE IF NOT EXISTS outbox_events (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    event_type VARCHAR(100) NOT NULL,
    aggregate_id BIGINT NOT NULL,
    payload_json TEXT NOT NULL,
    idempotency_key VARCHAR(255) NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    attempts INT NOT NULL DEFAULT 0,
    next_retry_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_error TEXT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NULL DEFAULT NULL,
    -- Khóa duy nhất chống chèn hoặc gửi trùng sự kiện outbox.
    CONSTRAINT uq_outbox_idempotency_key UNIQUE (idempotency_key)
);

-- Index hỗ trợ worker quét các sự kiện PENDING đã tới hạn retry.
CREATE INDEX idx_outbox_status_next_retry
    ON outbox_events (status, next_retry_at);

-- Bù mốc nộp đơn ban đầu cho các đơn mẫu đã có từ seed V3 (không sửa lại V1-V4).
INSERT INTO application_status_history (application_id, from_status, to_status, note, changed_by, created_at)
SELECT
    ja.id,
    NULL,
    'PENDING',
    'Application submitted',
    ja.created_by,
    ja.applied_at
FROM job_applications ja
WHERE NOT EXISTS (
    SELECT 1
    FROM application_status_history ash
    WHERE ash.application_id = ja.id
);

-- Bù mốc trạng thái hiện tại cho các đơn khác PENDING để timeline khớp với job_applications.status.
INSERT INTO application_status_history (application_id, from_status, to_status, note, changed_by, created_at)
SELECT
    ja.id,
    'PENDING',
    ja.status,
    ja.notes,
    COALESCE(ja.updated_by, 'SYSTEM'),
    COALESCE(ja.updated_at, ja.applied_at)
FROM job_applications ja
WHERE ja.status <> 'PENDING'
  AND NOT EXISTS (
      SELECT 1
      FROM application_status_history ash
      WHERE ash.application_id = ja.id
        AND ash.to_status = ja.status
  );
