# ADR-001: Dùng Transactional Outbox thay cho Kafka/RabbitMQ cho thông báo ứng tuyển

- Trạng thái: `Accepted`
- Ngày: `2026-12-27`

## 1. Bối cảnh (Context)

Khi ứng viên nộp đơn (`POST /api/v1/users/job-applications/jobseeker`) hoặc nhà tuyển dụng cập nhật trạng thái đơn (`PATCH /api/v1/jobs/applications/employer`), hệ thống phải đồng thời:

- Lưu trạng thái đơn trong `job_applications`
- Ghi mốc lịch sử vào `application_status_history`
- Gửi email thông báo qua Brevo REST API v3

Ràng buộc triển khai thực tế là hạ tầng miễn phí `$0/tháng` (Render Free `512MB RAM` / `0.1 CPU`, TiDB Cloud Serverless, Brevo Free `300` email/ngày). Hệ thống không có ngân sách cho message broker riêng nhưng vẫn cần đảm bảo không mất sự kiện khi dịch vụ email lỗi hoặc chậm, đồng thời không giữ DB lock/connection trong lúc gọi mạng ngoài.

## 2. Quyết định (Decision)

Áp dụng mẫu **Transactional Outbox** ngay trên MySQL/TiDB qua migration `V5__add_status_history_and_outbox.sql`:

- `OutboxService` chạy với `Propagation.MANDATORY` để bắt buộc caller mở transaction trước. Khi nộp hoặc cập nhật đơn, DB ghi `job_applications`, `application_status_history` và `outbox_events` (`UNIQUE uq_outbox_idempotency_key`, index `(status, next_retry_at)`) trong cùng một `@Transactional`.
- Hai loại sự kiện dùng idempotency key riêng:
  - `APPLICATION_SUBMITTED:{applicationId}`
  - `APPLICATION_STATUS_UPDATED:{applicationId}:{historyId}`
- `OutboxRelayWorker` chạy `@Scheduled` mỗi 10 giây (`outbox.relay.fixed-delay-ms=10000`, `batch-size <= 10`):
  - Claim atomic từng dòng từ `PENDING` sang `PROCESSING`.
  - Gọi `EmailSender.send(...)` (`BrevoEmailSender` khi có đủ biến `BREVO_API_KEY` + `BREVO_SENDER_EMAIL`, hoặc fallback `NoOpLogEmailSender`) **bên ngoài DB transaction**.
  - Thành công: chuyển `SENT`, xóa `last_error`.
  - Thất bại: tăng `attempts`, lưu thông báo lỗi rút gọn tối đa 500 ký tự; retry tối đa `5` lần (`outbox.relay.max-attempts=5`) với exponential backoff `30s * 2^(attempt - 1)` (số mũ tối đa `10`). Đạt ngưỡng thì chuyển `FAILED`.
- Trạng thái các nhóm `PENDING`, `PROCESSING`, `SENT`, `FAILED` được xuất công khai qua `GET /api/v1/system/status/public` để theo dõi trực tiếp.

## 3. Phương án đã cân nhắc (Alternatives Considered)

- **Gọi Brevo đồng bộ trong HTTP request:** dễ lỗi dual-write (DB commit xong nhưng gửi mail lỗi, hoặc gửi mail rồi DB rollback) và kéo dài latency API theo mạng ngoài.
- **Apache Kafka / RabbitMQ:** phát sinh thêm chi phí broker và vượt giới hạn `512MB RAM` trên Render Free, tăng phức tạp vận hành mà vẫn phải dùng Outbox hoặc Debezium để tránh dual-write giữa DB và broker.
- **Spring `@Async` / hàng đợi trong bộ nhớ:** mất toàn bộ email đang chờ khi container Render Free ngủ hoặc khởi động lại, không có lịch sử retry bền vững.

## 4. Đánh đổi và giới hạn đã biết (Trade-offs & Upgrade Path)

- Email có độ trễ tối đa ~10 giây theo chu kỳ polling, và tạm dừng khi Render Free sleep lúc không có traffic.
- Mỗi 10 giây phát sinh 1 truy vấn nhỏ dựa trên index `(status, next_retry_at)` với `LIMIT 10`, phù hợp quy mô portfolio/demo.
- Giới hạn hiện tại (đã ghi `shortcut:` trong `OutboxRelayWorker.java`): chưa có cơ chế tự thu hồi dòng bị kẹt ở `PROCESSING` nếu JVM tắt đột ngột giữa lúc gọi HTTP.
- **Khi nào nâng cấp:** thêm timeout thu hồi dòng `PROCESSING` quá hạn khi chạy nhiều replica Backend; chuyển sang Debezium CDC kết hợp Kafka/SQS khi lưu lượng sự kiện và số consumer độc lập tăng mạnh.
