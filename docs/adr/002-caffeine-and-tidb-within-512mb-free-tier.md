# ADR-002: Dùng Caffeine in-memory và TiDB Cloud Serverless trong giới hạn Render Free 512MB

- Trạng thái: `Accepted`
- Ngày: `2026-12-27`

## 1. Bối cảnh (Context)

Job Portal cần triển khai đầy đủ Frontend, Backend, cơ sở dữ liệu và gửi email ở mức chi phí `$0/tháng` trên:

- Frontend: Vercel Free (SPA tĩnh)
- Backend: Render Free (`512MB RAM`, `0.1 CPU`, tự ngủ sau 15 phút không có request)
- Database: TiDB Cloud Serverless Free
- Email: Brevo Free (`300` email/ngày)

Backend phải xử lý tìm kiếm/phân trang 1.000+ tin tuyển dụng, cache, rate limiting, Flyway migration `V1`–`V5` và Outbox relay mà không bị `OOMKilled`.

## 2. Quyết định (Decision)

- **Cache và rate limit trong tiến trình bằng Caffeine + Bucket4j:**
  - `CaffeineCacheConfig` giới hạn TTL và số phần tử cho 4 vùng cache (`jobs`: 5.000 mục / 10 phút, `companies`: 500 mục / 10 phút, `public-companies`: 100 mục / 5 phút, `roles`: 100 mục / 1 ngày) và bật `.recordStats()` để hiển thị hit rate tại `/system-status`.
  - `RateLimitFilter` dùng Bucket4j + Caffeine (`max-size=10000`, `expire-minutes=10`) với hạn mức `10` req/phút cho `/api/v1/auth/**`, `5` req/phút cho nộp đơn và `5` req/phút cho cập nhật trạng thái đơn nhằm chống spam và giữ quota `300` email/ngày của Brevo.
- **TiDB Cloud Serverless cho DB production miễn phí:** tương thích giao thức MySQL 8. Toàn bộ Flyway `V1`–`V5` chỉ dùng SQL chuẩn (không trigger, không stored procedure) để giữ tương thích giữa MySQL 8.4 cục bộ và TiDB Cloud.
- **Tinh chỉnh tài nguyên cho `512MB RAM` (`JobPortal/BE/Dockerfile` + `application-prod.properties`):**
  - JVM: `-XX:MaxRAMPercentage=65.0 -XX:+ExitOnOutOfMemoryError` để chừa headroom cho metaspace, native memory và OS.
  - Tomcat: `server.tomcat.threads.max=25`, `accept-count=50`.
  - HikariCP: `maximum-pool-size=5`, `minimum-idle=1`, `idle-timeout=300000`, `max-lifetime=600000`, `keepalive-time=120000`.
  - Logging & telemetry: tắt `spring.jpa.show-sql=false`, tắt OTLP export mặc định, hạ `LoggingAndPerformanceAspect` xuống `WARN`, xuất log JSON 1 dòng kèm `requestId`.
- **Trải nghiệm cold-start trên Frontend:** tăng `API_TIMEOUT` lên `65000` ms và bật banner thông báo khi request đầu tiên chờ quá 3 giây lúc Render Free đánh thức container.

## 3. Bằng chứng thực đo (Measured Evidence)

- **Benchmark k6 trên container giới hạn cứng `512MB RAM`** ([job-search-results.md](../benchmarks/job-search-results.md)):
  - Payload: `1,022.71 KiB` -> `19.57 KiB` (`-98.09%`).
  - Latency p95: `145.09 ms` -> `55.26 ms` (`-61.91%`).
  - Throughput: `245.67 RPS` -> `861.38 RPS` (`+250.63%`, `3.51x`).
  - Peak RAM: `345.6 MiB` -> `299.4 MiB / 512 MiB` (`58.48%`), `OOMKilled=false`.
- **Chạy thử container `SPRING_PROFILES_ACTIVE=prod` giới hạn `512MB RAM`:** thời gian khởi động `14.87s`, RAM ổn định `284.3 MiB / 512 MiB` (`55.53%`), `OOMKilled=false`, `0` dòng SQL thừa và `0` lỗi export OTLP.

## 4. Phương án đã cân nhắc (Alternatives Considered)

- **Managed Redis (Upstash / Render Redis):** phát sinh thêm độ trễ mạng, giới hạn command/eviction ở gói free và thêm cấu hình bảo mật, trong khi bản deploy hiện tại chỉ chạy 1 instance Backend.
- **VPS hoặc Managed MySQL trả phí:** vượt ngân sách `$0/tháng`.

## 5. Đánh đổi và ngưỡng nâng cấp (Trade-offs & Upgrade Path)

- Cache Caffeine và bucket giới hạn tần suất lưu trong RAM tiến trình nên bị xóa sạch khi container restart/sleep và không đồng bộ giữa nhiều replica.
- Render Free ngủ sau 15 phút rảnh gây độ trễ ~30–60 giây cho request đầu tiên.
- **Khi nào nâng cấp:** chuyển cache và rate limit sang Redis phân tán ngay khi chạy từ 2 replica Backend trở lên; nâng cấp instance always-on khi cần tránh cold-start; luôn chạy thử Flyway `V1`–`V5` cùng cấu hình TLS (`sslMode`) trên cluster TiDB Cloud thật trước khi mở traffic.
