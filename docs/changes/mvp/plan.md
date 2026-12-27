# Implementation Plan: Job Portal Portfolio Upgrade (Smart Recruitment Workflow)

Intent reference: [intent.md](./intent.md)

## Overview
Nâng cấp dự án Job Portal trong 10–14 ngày (4 phase, 16 task cỡ S/M, 4 checkpoint) theo hướng mũi nhọn **Backend (Spring Boot) + DevOps gọn** và deploy live **0 đồng**. Bản nâng cấp giải quyết triệt để các lỗ hổng phân quyền thật và dấu vết khóa học đang có trong repo, chuẩn hóa migration bằng Flyway để chạy đồng nhất trên Docker MySQL local và TiDB Cloud Serverless, bổ sung 2 tính năng đinh (**Server-side Job Search/Pagination kèm Benchmark k6 Trước/Sau** và **Application Timeline + Transactional Outbox gửi Email thật qua Brevo** kèm Bucket4j Rate Limit), rồi đóng gói thành bản demo 60 giây cho nhà tuyển dụng trên **Vercel Free + Render Free + TiDB Cloud Serverless + Brevo Free**.

## Architecture Decisions
1. **Stateless JWT + sửa luật phân quyền & gỡ CSRF trên Bearer API:** Sửa toàn bộ cú pháp `${id}` sai và đường dẫn thiếu `/` ở `PathConfig.java`, thêm kiểm tra prefix `Bearer ` ở `JwtTokenValidatorFilter.java`, chuyển `SessionCreationPolicy.STATELESS` và vô hiệu hóa CSRF cho API dùng JWT Bearer (tránh lỗi cookie `secure(false)` + `SameSite=Lax` khi FE ở Vercel gọi BE ở Render cross-domain). Đồng thời gỡ header `Accept: application/vnd.eazyapp+json;v=1.0` và lời gọi pre-flight CSRF thừa trong `FE/src/config/httpClient.js`.
2. **RFC 7807 `ProblemDetail` tương thích ngược với FE:** Định nghĩa domain exceptions (`ResourceNotFoundException`, `ForbiddenOperationException`, `ConflictException`, `BadRequestException`) và ánh xạ sang Spring `ProblemDetail` kèm thuộc tính custom `message` để `FE/src/context/AuthContext.jsx` (`error.response.data?.message`) không bị gãy. Khi gộp `LoginResponeDto` vào `LoginResponseDto`, giữ nguyên JSON field name (`message`, `userDto`, `jwt`) để tương thích `AuthContext.jsx` dòng 179.
3. **Flyway (`V1`–`V5`) làm nguồn schema duy nhất:** Chuyển `01-schema.sql` và `02-data.sql` vào `src/main/resources/db/migration/` (kèm `V3` seed 3 tài khoản demo thật + đơn ứng tuyển mẫu, `V4` index, `V5` status history & outbox) và bỏ bước copy `/docker-entrypoint-initdb.d/` trong `Dockerfile.mysql`. Nhờ vậy cắm vào DB local trống hay TiDB Cloud Serverless mới đều tự khởi tạo giống hệt nhau.
4. **Server-side Search (`JPA Specification` + `Pageable`) + Atomic Counter + Cache Stats:** Tạo `GET /api/v1/jobs/public` phân trang/lọc/sắp xếp ở DB kèm composite index (`status, posted_date`, `status, category, experience_level`, `status, work_type, remote`, `status, salary_min, salary_max`), cập nhật `applications_count` bằng câu JPQL/SQL atomic để tránh race condition, xóa cache `"public-companies"` khi tạo/đổi trạng thái job, và bật `.recordStats()` cho Caffeine.
5. **Transactional Outbox + Brevo REST API + Bucket4j:** Ghi `application_status_history` và `outbox_events` trong cùng `@Transactional` với thao tác nộp/duyệt đơn. Một `@Scheduled` worker đọc theo batch nhỏ, gọi Brevo REST API qua Spring `RestClient` (tự động fallback sang `NoOpLogEmailSender` khi thiếu `BREVO_API_KEY` để local/CI không cần key thật), hỗ trợ retry giới hạn và trạng thái `FAILED`. Gắn `RateLimitFilter` (Bucket4j) cho auth, apply và đổi trạng thái đơn để bảo vệ quota 300 email/ngày.
6. **Zero-cost Cloud-Native Deployment (512MB RAM):** Frontend deploy trên **Vercel Free** (kèm `vercel.json` SPA rewrite); Backend deploy trên **Render Hobby Free Web Service** bằng cách kéo Docker image `hunghayho/job-portal-backend:latest` do GitHub Actions build/push + quét Trivy rồi gọi **Render Deploy Hook** (bảo toàn 500 build minutes); DB dùng **TiDB Cloud Serverless** (TLS, `HikariCP maximum-pool-size=5`, `spring.jpa.show-sql=false`, JVM `-XX:MaxRAMPercentage=65.0`).

## Dependency Graph
```text
Phase 1: Foundation & Security
  Task 1 (PathConfig + Stateless JWT + httpClient)
    ├── Task 2 (BOLA/IDOR Ownership check)
    ├── Task 3 (Cleanup tutorial clutter + LoginResponseDto)
    └── Task 4 (Domain exceptions + ProblemDetail)
  Task 5 (Flyway V1-V3 + demo accounts seed) [needs Task 3 DTO check; sequential migrations]
          │
          ▼  [Checkpoint 1: Foundation & Security Gate]
Phase 2: Server-Side Search & Benchmark
  Task 6 (V4 indexes + atomic counter + cache eviction) [needs Task 5]
    └── Task 7 (GET /api/v1/jobs/public + /jobs/{id}/public)
          └── Task 8 (FE Jobs.jsx + JobDetail.jsx URL sync)
  Task 9 (k6 Before/After benchmark) [needs Task 7; baseline captured before cutover]
          │
          ▼  [Checkpoint 2: Search Performance & Concurrency Gate]
Phase 3: Timeline, Outbox & Rate Limit
  Task 10 (V5 status_history + outbox tables + Timeline API) [needs Task 6]
    ├── Task 11 (OutboxService + RelayWorker + Brevo sender)
    └── Task 13 (FE ApplicationTimeline UI) [can run in parallel with Task 11 after API contract frozen]
  Task 12 (Bucket4j RateLimitFilter) [needs Task 1]
          │
          ▼  [Checkpoint 3: Async Workflow & Rate Limit Gate]
Phase 4: Recruiter UX, CI/CD & Live Deploy
  Task 14 (1-click Demo Login + cold-start banner + /system-status) [needs Tasks 5, 11]
  Task 15 (CorrelationIdFilter + 512MB prod profile + CI/CD Trivy/JaCoCo/Hook) [needs Tasks 11, 14]
  Task 16 (vercel.json + ADRs + Portfolio README + Live Smoke Test) [needs Tasks 9, 14, 15]
          │
          ▼  [Checkpoint 4: Production Launch & Portfolio Gate]
```

## Task List

Chi tiết acceptance criteria, lệnh verification và danh sách file nằm ở [todo.md](./todo.md).

### Phase 1: Foundation, Security & Flyway (Days 1–3)
- [x] Task 1: Fix Broken Authorization Rules & Stateless JWT Config (M)
- [x] Task 2: Enforce Employer Ownership (BOLA/IDOR Fix) on Job Applications (S)
- [x] Task 3: Remove Course/Tutorial Clutter & Consolidate `LoginResponseDto` (S)
- [x] Task 4: Add Domain Exceptions, RFC 7807 `ProblemDetail` & Apply Validation (M)
- [x] Task 5: Integrate Flyway Migrations & Seed Demo Accounts + Sample Applications (M)
- [x] **Checkpoint 1:** Foundation & Security Gate

### Phase 2: Server-Side Job Search, Concurrency & k6 Benchmark (Days 4–6)
- [x] Task 6: Add Search Indexes, Atomic Application Counter & Cache Eviction (M)
- [x] Task 7: Build Paginated Job Search API (`GET /api/v1/jobs/public` & `/jobs/{id}/public`) (M)
- [x] Task 8: Wire Frontend `Jobs.jsx` to Server-Side Pagination & URL Filter Sync (M)
- [x] Task 9: Write & Run k6 Before/After Performance Benchmark (S)
- [x] **Checkpoint 2:** Search Performance & Concurrency Gate

### Phase 3: Application Timeline, Transactional Outbox & Rate Limiting (Days 7–10)
- [x] Task 10: Add Application Status History Schema & Timeline API (M)
- [x] Task 11: Implement Transactional Outbox Publisher, Brevo Email Worker & Retry Logic (M)
- [x] Task 12: Add Bucket4j Rate Limiting on Auth, Apply & Status Update Endpoints (S)
- [x] Task 13: Build Application Timeline UI for Job Seekers & Employers (M)
- [x] **Checkpoint 3:** Async Workflow & Rate Limit Gate

### Phase 4: Recruiter 60s Experience, CI/CD Hardening & Zero-Cost Live Deploy (Days 11–13)
- [x] Task 14: Add 1-Click Demo Login, Cold-Start UX & Live `/system-status` Page (M)
- [x] Task 15: Add Correlation ID Logging, 512MB Prod Tuning & CI/CD Security/Deploy Pipeline (M)
- [ ] Task 16: Configure Vercel/Render/TiDB/Brevo Live Deploy, ADRs & Portfolio README (S) *(đã xong 4 file repo; chờ deploy live & smoke test trên Vercel/Render/TiDB/Brevo)*
- [ ] **Checkpoint 4:** Production Launch & Portfolio Gate

## Parallelization Opportunities
- **Bắt buộc chạy tuần tự:** Toàn bộ Flyway migrations (`V1` -> `V2` -> `V3` -> `V4` -> `V5`) và chuỗi `Task 1 -> Task 2/4`.
- **Có thể làm song song:**
  - `Task 2`, `Task 3`, `Task 4` có thể tách nhánh song song sau khi xong `Task 1` (lưu ý `JobServiceImpl.java` giao nhau giữa Task 2 và Task 4 nên nên merge tuần tự).
  - Sau khi chốt API contract ở `Task 10`, `Task 11` (Outbox/Brevo worker) và `Task 13` (FE Timeline UI) chạy song song được; `Task 12` (Bucket4j) độc lập hoàn toàn.
  - Kịch bản k6 (`Task 9`) và 2 bài ADR (`Task 16`) có thể soạn thảo trước trong lúc chạy BE.

## Risks and Mitigations
| Risk | Impact | Mitigation |
|------|--------|------------|
| TiDB Cloud Serverless lệch hành vi DDL/TLS so với MySQL 8.4 | High | Không dùng trigger/stored procedure; thử chạy Flyway V1–V5 sớm trên instance TiDB Cloud thật trước khi cấu hình Render; cấu hình rõ `sslMode`/CA cert trong `DB_URL`. |
| Render Free (512MB RAM) bị OOMKilled khi tải đỉnh hoặc chạy Outbox | High | Giới hạn JVM `-XX:MaxRAMPercentage=65.0`, `HikariCP maximum-pool-size=5`, tắt `spring.jpa.show-sql`, giảm batch size Outbox (`<= 10`), kiểm tra trước bằng `docker run --memory=512m` + k6. |
| Render Free sleep sau 15 phút (cold-start 30–60 giây) làm HR tưởng app chết | Med | FE hiển thị thông báo thân thiện khi request đầu vượt 3 giây; thiết lập timeout Axios đủ dài (65s) cho lần đánh thức đầu. |
| Spam bản demo public làm cạn quota 300 email/ngày của Brevo | High | Gắn Bucket4j rate limit (`Task 12`) trên auth/apply/status update; chỉ gửi email tới địa chỉ hợp lệ do người test nhập hoặc email demo đã cấu hình allow-list/log mode khi cần. |
| Sửa `LoginResponseDto` hoặc `GlobalExceptionHandler` làm gãy đăng nhập FE | High | Giữ nguyên JSON key `userDto` và `jwt` (hoặc cập nhật đồng bộ trong cùng Task 3), giữ field `message` trong `ProblemDetail`, và test đăng nhập thực tế ở Checkpoint 1. |
| Thay đổi `PathConfig` khiến route hợp lệ bị 403 nhầm hoặc route public bị 401 | High | Viết `SecurityAuthorizationTest` kiểm tra đầy đủ ma trận Unauthenticated / `ROLE_JOB_SEEKER` / `ROLE_EMPLOYER` / `ROLE_ADMIN`. |

## Verified Codebase Pitfalls (from read-only audit)
- `JobPortal/BE/src/main/java/com/example/BE/security/PathConfig.java`: dùng sai placeholder `${jobId}`, `${id}`, `${userId}` (thay vì `{id}` / `*`) và `publicPath()` thiếu `/` đầu dòng (`"api/v1/..."`), làm Spring Security không khớp luật phân quyền.
- `JobPortal/BE/src/main/java/com/example/BE/security/filter/JwtTokenValidatorFilter.java`: gọi `authHeader.substring(7)` mà chưa kiểm tra `authHeader.startsWith("Bearer ")`.
- `JobPortal/BE/src/main/java/com/example/BE/job/service/impl/JobServiceImpl.java`: `getApplicationsByJobForEmployer` và `updateJobApplication` không kiểm tra quyền sở hữu job/company của Employer (BOLA/IDOR).
- `JobPortal/BE/src/main/java/com/example/BE/company/controller/CompanyController.java`: in `System.out.println("so luong" + companyList.size())` và trả toàn bộ 30 công ty + 1.000 job trong 1 response chưa phân trang.
- `JobPortal/BE/src/main/resources/sql/02-data.sql`: có 30 công ty, 1.000 job, 3 role nhưng **0 user** và **0 job_applications**, trong khi `JobPortal/FE/src/pages/Login.jsx` lại hardcode tài khoản mẫu `EazyBytes@1803` (`john@gmail.com`, `sanjana@gmail.com`, `admin@gmail.com`) không hề tồn tại trong DB.
- `JobPortal/FE/src/context/AuthContext.jsx`: đọc `response.data.jwt` và `response.data.userDto` (khớp `LoginResponeDto` gõ nhầm) và đọc `error.response.data?.message`.
- `JobPortal/FE/src/config/httpClient.js`: còn gắn header `Accept: application/vnd.eazyapp+json;v=1.0` và tự động gọi `/csrf-token/public` trước mọi request ghi; đồng thời `AuthContext.jsx` chứa `DUMMY_USERS` thừa từ template.
- `JobPortal/BE/src/main/resources/Observability/*.png` (3 ảnh bài giảng) và `TodoDto.java` đang bị đóng gói thừa vào source/JAR.
- `JobPortal/BE/src/main/java/com/example/BE/cache/CaffeineCacheConfig.java`: chưa bật `.recordStats()` nên chưa đo được cache hit rate cho `/system-status`.
- `JobPortal/BE/src/main/java/com/example/BE/user/service/impl/UserServiceImpl.java`: `applyForJob` và `withdrawApplication` tăng/giảm `applicationsCount` trên bộ nhớ thay vì atomic SQL update, chưa chặn job `CLOSED`/hết hạn.

## Open Questions (to confirm right before Task 16)
- Tên tài khoản Docker Hub (`DOCKERHUB_USERNAME`) và domain Vercel dự kiến để điền chính xác vào `APP_CORS_ALLOWED_ORIGINS` và `README.md`.
- Xác nhận email người gửi (`BREVO_SENDER_EMAIL`) sẽ dùng trên Brevo Free để kiểm tra khả năng vào inbox Gmail không bị rơi vào Spam.
