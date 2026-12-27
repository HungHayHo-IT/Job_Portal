# Smart Recruitment Workflow & Zero-Cost Production Upgrade

## Problem Statement
Làm thế nào để biến Job Portal từ một dự án CRUD chạy cục bộ (còn lỗ hổng phân quyền thật và điểm nghẽn tải 1.000 job cùng lúc) thành một sản phẩm chạy live 0 đồng có chiều sâu Backend + DevOps, đủ sức gây ấn tượng trong 2 phút xem CV/GitHub và trả lời sâu ở vòng phỏng vấn Fresher–Junior — trong vòng 1–2 tuần?

## Recommended Direction
Chọn **Hướng A (Smart Recruitment Workflow)** kết hợp 2 mảnh gọn từ Hướng C (**Đăng nhập Demo 1-click cho 3 vai trò** và trang **`/system-status`**) trên nền tảng vá bảo mật, tích hợp Flyway và deploy 0 đồng.

Hướng này cân bằng tốt giữa trải nghiệm sản phẩm nhìn thấy ngay và chiều sâu kỹ thuật khi bị hỏi sâu. HR/Tech Lead bấm link từ CV có thể đăng nhập bằng 1 click, lọc 1.000 job mượt theo URL, thử quy trình ứng tuyển/duyệt hồ sơ để xem **Timeline lịch sử trạng thái** và nhận **Email thông báo thật**. Khi vào phòng phỏng vấn, bạn có 4 câu chuyện Backend & DevOps rõ ràng kèm bằng chứng thực tế: vá lỗi phân quyền OWASP BOLA/IDOR có test kiểm chứng, tối ưu truy vấn + benchmark k6 Trước/Sau, xử lý bất đồng bộ bằng **Transactional Outbox Pattern** trong giới hạn 512MB RAM, và CI/CD tự động quét bảo mật + deploy live.

Kiến trúc deploy 0 đồng đã chốt:
`Vercel Free (React FE)` -> `Render Hobby Free Web Service (Spring Boot Docker Image từ Docker Hub, 512MB RAM)` -> `TiDB Cloud Serverless (MySQL-compatible, TLS)` + `Brevo Free API (300 email/ngày)`.

## Key Assumptions to Validate
- [ ] **Deploy 0 đồng không phát sinh `compute costs`:** Tạo Web Service chọn đúng instance **Free ($0/mo, 512MB RAM, 0.1 CPU, 750h/tháng)** trên Render; tạo cụm **TiDB Cloud Serverless** (5 GiB storage/instance, không yêu cầu thẻ); theo dõi mục Billing sau 24 giờ đầu.
- [ ] **Spring Boot + Flyway + Caffeine + Outbox worker chạy ổn trong 512MB RAM:** Chạy container cục bộ với `docker run --memory=512m` và đo `docker stats` trong lúc bắn k6 trước khi đẩy lên Render.
- [ ] **TiDB Cloud Serverless tương thích với Flyway + Hibernate MySQL dialect + TLS:** Chạy thử migration V1–V5 trực tiếp vào instance TiDB Cloud trống với `sslMode=VERIFY_IDENTITY` (hoặc `useSSL=true&requireSSL=true`) trước khi gắn vào Render.
- [ ] **Brevo free-tier gửi được email tới Gmail cá nhân không cần mua domain:** Xác minh sender email trên Brevo free và gửi thử 1 email bằng API key trước khi code worker hoàn chỉnh.
- [ ] **Rate limit bảo vệ được quota email free (300 mail/ngày) trên bản public:** Viết test bắn vượt ngưỡng vào endpoint auth/apply/update status phải trả đúng HTTP `429 Too Many Requests`.

## MVP Scope (10–14 ngày)

### Chặng 1 — Dọn nền, Vá bảo mật & Flyway (Ngày 1–3)
- Vá lỗi cú pháp `${jobId}` / `${id}` / `${userId}` và thiếu `/` đầu dòng trong `PathConfig.java`, guard prefix `Bearer ` trong `JwtTokenValidatorFilter.java`, chuyển security sang `STATELESS` và gỡ CSRF trên `/api/**` Bearer; kiểm tra quyền sở hữu công ty/job (chặn BOLA/IDOR) trong `JobServiceImpl.java`; viết integration test kiểm chứng 401/403.
- Dọn dấu vết khóa học: xóa `src/main/resources/Observability/*.png`, `TodoDto.java`, gộp `LoginResponeDto.java` vào `LoginResponseDto.java` (giữ nguyên JSON field `userDto`/`jwt` cho FE), xóa `System.out.println` ở `CompanyController.java`.
- Chuẩn hóa lỗi bằng domain exceptions + `ProblemDetail` (RFC 7807) trong `GlobalExceptionHandler.java` kèm thuộc tính `message` để `AuthContext.jsx` vẫn đọc được lỗi; chặn apply trùng/job `CLOSED`/hết hạn.
- Tích hợp **Flyway** (`V1__schema.sql`, `V2__seed_companies_jobs_roles.sql`, `V3__seed_demo_accounts_and_applications.sql`) làm nguồn schema duy nhất cho cả Docker MySQL local và TiDB Cloud Serverless.

### Chặng 2 — Server-side Job Search, Concurrency & k6 Benchmark (Ngày 4–6)
- Thêm composite index trong Flyway (`V4__add_job_search_indexes.sql`), chuyển tăng/giảm `applications_count` sang atomic SQL update, sửa cache invalidation cho `"public-companies"` khi tạo/đóng job.
- Xây dựng API `GET /api/v1/jobs/public` (`JPA Specification` + `Pageable`) và `GET /api/v1/jobs/{id}/public`.
- Cập nhật `Jobs.jsx` và `JobDetail.jsx` gọi API phân trang + đồng bộ bộ lọc lên URL query params.
- Viết kịch bản **k6** và lưu bảng số liệu benchmark **Trước vs Sau** (payload size, latency p95, throughput, số câu SQL) vào `docs/benchmarks/job-search-results.md`.

### Chặng 3 — Application Timeline, Transactional Outbox & Rate Limiting (Ngày 7–10)
- Thêm bảng `application_status_history` và `outbox_events` (`V5__add_status_history_and_outbox.sql`) cùng API xem timeline ứng tuyển theo đúng quyền sở hữu (Job Seeker chủ đơn hoặc Employer chủ job).
- Cài đặt **Transactional Outbox** (`OutboxService` + `OutboxRelayWorker` `@Scheduled`) gọi Brevo REST API qua Spring `RestClient` (có `NoOpLogEmailSender` fallback khi không cấu hình `BREVO_API_KEY`), retry giới hạn và trạng thái `FAILED` khi hết lượt.
- Gắn **Bucket4j Rate Limiting** cho các endpoint auth, apply và đổi trạng thái đơn ứng tuyển (trả HTTP `429`).
- Hiển thị Timeline lịch sử trạng thái ở `AppliedJobs.jsx` và `JobApplicants.jsx`.

### Chặng 4 — Trải nghiệm 60 giây, CI/CD & Deploy Live 0 đồng (Ngày 11–13)
- Thêm nút **Đăng nhập Demo 1-click** (khớp tài khoản thật trong `V3__seed_demo_accounts_and_applications.sql`), thông báo **cold-start (~30–60 giây)** khi Render đang thức dậy, và trang `/system-status` gọn hiển thị health, cache hit rate của Caffeine và số sự kiện outbox.
- Thêm `CorrelationIdFilter` (MDC), `application-prod.properties` tối ưu 512MB RAM (`HikariCP maximum-pool-size=5`, `show-sql=false`), tinh chỉnh JVM trong `BE/Dockerfile`, và nâng cấp GitHub Actions (`ci.yml` có JaCoCo + `publish-image.yml` có Trivy scan + trigger Render Deploy Hook + smoke test `/actuator/health`).
- Thêm `JobPortal/FE/vercel.json` (SPA rewrite), viết 2 bài ADR ngắn (`001-transactional-outbox-over-kafka.md`, `002-caffeine-and-tidb-within-512mb-free-tier.md`), và rút gọn `README.md` đưa link Live Demo + bảng k6 lên đầu.

## Not Doing (and Why)
- **AI phân tích CV (Hướng B)** — phụ thuộc quota LLM bên thứ 3 và tốn 4–5 ngày chỉnh prompt/UI, dễ làm trễ hạn 1–2 tuần và loãng mũi nhọn BE/DevOps.
- **Kafka / RabbitMQ / Redis riêng** — vượt giới hạn 512MB RAM free-tier và dễ phát sinh `compute costs`; Transactional Outbox + Caffeine giải bài toán thực tế gọn hơn và tạo lý do kiến trúc thuyết phục khi phỏng vấn.
- **Kubernetes trên cloud trả phí (EKS/GKE)** — tốn tiền duy trì hàng tháng; giữ sẵn bộ manifest Kind cục bộ ở `JobPortal/k8s/` là đủ để trao đổi kiến thức K8s.
- **WebSocket / Chat realtime** — tốn công xử lý kết nối stateful trên nền tảng free-tier hay sleep; Email thật + Timeline đã đủ thể hiện luồng cập nhật trạng thái ứng viên–nhà tuyển dụng.
- **Refresh Token rotation / OAuth2 Google Login trong MVP** — lùi sang V2 để giữ tiến độ 1–2 tuần.
- **Chuyển file CV/avatar sang Object Storage (R2/Supabase Storage)** — chỉ cân nhắc sau khi xong MVP để tránh lan man khỏi 2 tính năng đinh.

## Resolved Decisions
1. **Cơ sở dữ liệu cloud free-tier:** Giữ nguyên **MySQL**, dùng **TiDB Cloud Serverless** (Aiven đã ngừng gói Free MySQL, chỉ còn Free PostgreSQL). Không cần chuyển cú pháp SQL sang PostgreSQL.
2. **Nền tảng deploy Backend:** Dùng **Render Hobby — Web Service Free ($0/mo)**, kéo Docker image prebuilt từ Docker Hub qua **Render Deploy Hook** từ GitHub Actions để tiết kiệm 500 build minutes và tránh phát sinh `compute costs`.
3. **Frontend & Email:** **Vercel Free** cho React FE và **Brevo Free** (300 email/ngày, không cần domain riêng) cho Outbox email worker.
