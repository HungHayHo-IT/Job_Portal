# Task List: Job Portal Portfolio Upgrade

Plan reference: [plan.md](./plan.md)
Intent reference: [intent.md](./intent.md)

---

## Phase 1: Foundation, Security & Flyway (Days 1–3)

### Task 1: Fix Broken Authorization Rules & Stateless JWT Config
**Description:** Sửa lỗ hổng phân quyền nghiêm trọng trong `PathConfig.java` (thay `${jobId}`/`${id}`/`${userId}` bằng cú pháp Ant/PathPattern chuẩn `{id}` và thêm `/` đầu dòng cho `publicPath()`, bỏ trùng lặp), kiểm tra an toàn prefix `Bearer ` trong `JwtTokenValidatorFilter.java`, chuyển `JobPortalSecurityConfig.java` sang `SessionCreationPolicy.STATELESS` và gỡ CSRF cho API JWT (tránh gãy cookie cross-domain Vercel <-> Render). Đồng thời dọn header `Accept: application/vnd.eazyapp+json;v=1.0` và pre-flight CSRF thừa trong `FE/src/config/httpClient.js`.

**Acceptance criteria:**
- [x] Request chưa đăng nhập vào `/api/v1/companies/admin`, `/api/v1/users/1/role/employer/admin`, `/api/v1/jobs/1/status/employer` trả HTTP `401`.
- [x] Token `ROLE_JOB_SEEKER` gọi các endpoint Admin/Employer (bao gồm đường dẫn có path variable ID) trả HTTP `403`.
- [x] Header `Authorization` không bắt đầu bằng `Bearer ` không gây `StringIndexOutOfBoundsException` mà trả HTTP `401` sạch; FE gửi request POST/PATCH/DELETE không còn cần gọi `/csrf-token/public`.

**Verification:**
- [x] Tests pass: `cd JobPortal/BE; .\mvnw.cmd test -Dtest=SecurityAuthorizationTest`
- [x] Build succeeds: `cd JobPortal/FE; npm run lint; npm run build`
- [ ] Manual check: dùng `curl` thử gọi `PATCH /api/v1/users/1/role/employer/admin` bằng token `ROLE_JOB_SEEKER` xác nhận nhận `403`.

**Dependencies:** None

**Files likely touched:**
- `JobPortal/BE/src/main/java/com/example/BE/security/PathConfig.java`
- `JobPortal/BE/src/main/java/com/example/BE/security/filter/JwtTokenValidatorFilter.java`
- `JobPortal/BE/src/main/java/com/example/BE/security/JobPortalSecurityConfig.java`
- `JobPortal/FE/src/config/httpClient.js`
- `JobPortal/BE/src/test/java/com/example/BE/security/SecurityAuthorizationTest.java` (new)

**Estimated scope:** Medium (5 files)

---

### Task 2: Enforce Employer Ownership (BOLA/IDOR Fix) on Job Applications
**Description:** Chặn lỗ hổng BOLA/IDOR trong `JobController.java` và `JobServiceImpl.java`: khi Employer xem danh sách ứng viên (`GET /api/v1/jobs/applications/{jobId}/employer`) hoặc cập nhật trạng thái/ghi chú đơn ứng tuyển (`PATCH /api/v1/jobs/applications/employer`), bắt buộc kiểm tra job/đơn đó thuộc đúng `company` của Employer đang đăng nhập (truyền `authentication.getName()` xuống service).

**Acceptance criteria:**
- [x] Employer A không thể đọc danh sách ứng viên của job thuộc công ty Employer B (bị từ chối quyền truy cập).
- [x] Employer A không thể cập nhật trạng thái hoặc ghi chú của đơn ứng tuyển thuộc công ty Employer B.
- [x] Employer A vẫn xem và cập nhật bình thường các đơn ứng tuyển thuộc công ty của chính mình.

**Verification:**
- [x] Tests pass: `cd JobPortal/BE; .\mvnw.cmd test -Dtest=JobServiceAuthorizationTest`
- [x] Build succeeds: `cd JobPortal/BE; .\mvnw.cmd test-compile`
- [ ] Manual check: gọi API bằng 2 tài khoản Employer khác công ty để xác nhận chặn chéo.

**Dependencies:** Task 1

**Files likely touched:**
- `JobPortal/BE/src/main/java/com/example/BE/job/controller/JobController.java`
- `JobPortal/BE/src/main/java/com/example/BE/job/service/IJobService.java`
- `JobPortal/BE/src/main/java/com/example/BE/job/service/impl/JobServiceImpl.java`
- `JobPortal/BE/src/main/java/com/example/BE/repository/JobApplicationRepository.java`
- `JobPortal/BE/src/test/java/com/example/BE/service/JobServiceAuthorizationTest.java` (new)

**Estimated scope:** Small-Medium (5 files)

---

### Task 3: Remove Course/Tutorial Clutter & Consolidate `LoginResponseDto`
**Description:** Xóa dấu vết bài giảng trong repo: xóa 3 ảnh `src/main/resources/Observability/*.png` (tránh phình file JAR), xóa `TodoDto.java`, bỏ `System.out.println` ở `CompanyController.java`, và gộp `LoginResponeDto.java` (gõ nhầm) vào `LoginResponseDto.java` nhưng giữ nguyên JSON contract (`message`, `userDto`, `jwt`) để không làm gãy `FE/src/context/AuthContext.jsx`.

**Acceptance criteria:**
- [x] Không còn `Observability/*.png`, `TodoDto.java`, `LoginResponeDto.java` và `System.out.println` trong `CompanyController.java`.
- [x] `AuthController.apiLogin` dùng `LoginResponseDto` và vẫn serialize ra đúng các key JSON `message`, `userDto`, `jwt`.
- [x] Toàn bộ test hiện có biên dịch và chạy pass.

**Verification:**
- [x] Tests pass: `cd JobPortal/BE; .\mvnw.cmd test`
- [x] Build succeeds: `cd JobPortal/BE; .\mvnw.cmd package -DskipTests`
- [ ] Manual check: đăng nhập thử trên FE hoặc qua `curl` xác nhận response body vẫn chứa `userDto` và `jwt`.

**Dependencies:** None

**Files likely touched:**
- `JobPortal/BE/src/main/java/com/example/BE/auth/AuthController.java`
- `JobPortal/BE/src/main/java/com/example/BE/dto/LoginResponseDto.java`
- `JobPortal/BE/src/main/java/com/example/BE/dto/LoginResponeDto.java` (delete)
- `JobPortal/BE/src/main/java/com/example/BE/dto/TodoDto.java` (delete)
- `JobPortal/BE/src/main/java/com/example/BE/company/controller/CompanyController.java`
- `JobPortal/BE/src/main/resources/Observability/*` (delete)

**Estimated scope:** Small (3 code files + asset deletions)

---

### Task 4: Add Domain Exceptions, RFC 7807 `ProblemDetail` & Apply Validation
**Description:** Tạo các exception nghiệp vụ gọn (`ResourceNotFoundException`, `ForbiddenOperationException`, `ConflictException`, `BadRequestException` gộp trong package `exception`) và nâng cấp `GlobalExceptionHandler.java` trả về RFC 7807 `ProblemDetail` (luôn kèm property `message` để `AuthContext.jsx` và FE error handlers vẫn đọc được thông báo lỗi). Thay các `throw new RuntimeException(...)` trong `JobServiceImpl.java` và `UserServiceImpl.java` sang exception đúng HTTP status (400/403/404/409 thay vì toàn 500), đồng thời chặn ứng viên apply vào job không phải `ACTIVE` hoặc đã quá hạn.

**Acceptance criteria:**
- [x] Không tìm thấy job/user/company trả HTTP `404`; sai quyền sở hữu trả `403`; apply trùng hoặc job đã `CLOSED`/hết hạn trả `409`; dữ liệu/trạng thái không hợp lệ trả `400`.
- [x] Response lỗi có `type`, `title`, `status`, `detail` chuẩn RFC 7807 và property `message` (giữ tương thích FE).
- [x] Exception không mong muốn (500) không lộ stack trace hay message nhạy cảm của DB ra client.

**Verification:**
- [x] Tests pass: `cd JobPortal/BE; .\mvnw.cmd test -Dtest=GlobalExceptionHandlerTest,JobServiceAuthorizationTest`
- [x] Build succeeds: `cd JobPortal/BE; .\mvnw.cmd test-compile`
- [x] Manual check: thử apply 2 lần cùng 1 job xác nhận trả `409` JSON có `detail` và `message`.

**Dependencies:** Task 2

**Files likely touched:**
- `JobPortal/BE/src/main/java/com/example/BE/exception/GlobalExceptionHandler.java`
- `JobPortal/BE/src/main/java/com/example/BE/exception/ApiExceptions.java` (new, chứa 4 static/top-level classes gọn hoặc file riêng tối thiểu)
- `JobPortal/BE/src/main/java/com/example/BE/job/service/impl/JobServiceImpl.java`
- `JobPortal/BE/src/main/java/com/example/BE/user/service/impl/UserServiceImpl.java`
- `JobPortal/BE/src/test/java/com/example/BE/exception/GlobalExceptionHandlerTest.java` (new)

**Estimated scope:** Medium (5 files)

---

### Task 5: Integrate Flyway Migrations & Seed Demo Accounts + Sample Applications
**Description:** Thêm `flyway-core` và `flyway-mysql` vào `pom.xml`, bật Flyway trong `application.properties`, chuyển `01-schema.sql` thành `V1__schema.sql` và `02-data.sql` thành `V2__seed_companies_jobs_roles.sql`, thêm `V3__seed_demo_accounts_and_applications.sql` tạo 3 tài khoản demo thật (khớp email ở `Login.jsx` hoặc chuẩn hóa rõ cho `JOB_SEEKER`, `EMPLOYER` đã gắn company, `ADMIN` dùng BCrypt hash) cùng vài đơn ứng tuyển mẫu. Dọn `Dockerfile.mysql` không còn copy SQL vào `/docker-entrypoint-initdb.d/` để tránh chạy trùng schema.

**Acceptance criteria:**
- [x] Khi khởi động trên DB MySQL trống, Flyway tự động chạy sạch `V1`, `V2`, `V3` (30 công ty, 1.000 job, 3 role, 3 tài khoản demo, >= 5 đơn ứng tuyển mẫu).
- [x] Khởi động lại lần 2 không lỗi trùng khóa hay chạy lại seed.
- [x] `BE/src/main/resources/sql/Dockerfile.mysql` không còn chạy script khởi tạo trùng lặp với Flyway; cấu hình JDBC và Flyway không chứa mật khẩu hardcode.

**Verification:**
- [x] Tests pass: `cd JobPortal/BE; .\mvnw.cmd verify` (chạy trên DB MySQL sạch trong Docker hoặc CI service)
- [x] Build succeeds: `cd JobPortal/BE; .\mvnw.cmd package -DskipTests`
- [x] Manual check: `docker compose down -v; docker compose up --build -d` -> kiểm tra log thấy `Successfully applied 3 migrations` và đăng nhập thành công cả 3 tài khoản demo.

**Dependencies:** Task 3

**Files likely touched:**
- `JobPortal/BE/pom.xml`
- `JobPortal/BE/src/main/resources/application.properties`
- `JobPortal/BE/src/main/resources/db/migration/V1__schema.sql` (new)
- `JobPortal/BE/src/main/resources/db/migration/V2__seed_companies_jobs_roles.sql` (new)
- `JobPortal/BE/src/main/resources/db/migration/V3__seed_demo_accounts_and_applications.sql` (new)
- `JobPortal/BE/src/main/resources/sql/Dockerfile.mysql`

**Estimated scope:** Medium (5–6 files; migrate/seed data SQL)

---

### Checkpoint 1: After Tasks 1–5 (Foundation & Security Gate)
- [x] `cd JobPortal/BE; .\mvnw.cmd verify` pass toàn bộ (gồm `SecurityAuthorizationTest`, `JobServiceAuthorizationTest`, `GlobalExceptionHandlerTest`).
- [x] `cd JobPortal/FE; npm run lint; npm run build` pass sạch.
- [x] Chạy Docker Compose trên DB trống: Flyway áp dụng V1–V3 sạch, đăng nhập được cả 3 vai trò (Job Seeker / Employer / Admin), Job Seeker gọi endpoint Admin/Employer bị `403`, Employer khác công ty không đọc/sửa được ứng viên của nhau.
- [x] Review nhanh kết quả với người dùng trước khi sang Phase 2.

---

## Phase 2: Server-Side Job Search, Concurrency & k6 Benchmark (Days 4–6)

### Task 6: Add Search Indexes, Atomic Application Counter & Cache Eviction
**Description:** Thêm migration `V4__add_job_search_indexes.sql` tạo composite index phục vụ lọc/sắp xếp `jobs` (`status, posted_date`, `status, category, experience_level`, `status, work_type, remote`, `status, salary_min, salary_max`). Chuyển tăng/giảm `applications_count` trong `UserServiceImpl.java` sang atomic SQL update trong `JobRepository.java` (chặn race condition và không âm), đồng thời bổ sung `@CacheEvict(cacheNames = {"public-companies", "jobs"}, allEntries = true)` khi tạo hoặc đổi trạng thái job trong `JobServiceImpl.java`.

**Acceptance criteria:**
- [x] `V4__add_job_search_indexes.sql` áp dụng sạch và `SHOW INDEX FROM jobs` có đủ index tìm kiếm/sắp xếp.
- [x] Tăng/giảm `applications_count` dùng atomic `@Modifying` query (`COALESCE(applications_count, 0) + 1` và `CASE WHEN applications_count > 0 THEN applications_count - 1 ELSE 0 END`), có test kiểm chứng không mất lượt đếm hoặc về âm.
- [x] Tạo job mới hoặc đóng job (`ACTIVE` -> `CLOSED`) xóa ngay cache `"public-companies"` và `"jobs"`.

**Verification:**
- [x] Tests pass: `cd JobPortal/BE; .\mvnw.cmd test -Dtest=JobConcurrencyAndCacheTest`
- [x] Build succeeds: `cd JobPortal/BE; .\mvnw.cmd test-compile`
- [x] Manual check: dùng `EXPLAIN` trên MySQL kiểm tra truy vấn lọc theo `status`, `category`, `posted_date` tận dụng index mới.

**Dependencies:** Task 5

**Files likely touched:**
- `JobPortal/BE/src/main/resources/db/migration/V4__add_job_search_indexes.sql` (new)
- `JobPortal/BE/src/main/java/com/example/BE/repository/JobRepository.java`
- `JobPortal/BE/src/main/java/com/example/BE/user/service/impl/UserServiceImpl.java`
- `JobPortal/BE/src/main/java/com/example/BE/job/service/impl/JobServiceImpl.java`
- `JobPortal/BE/src/test/java/com/example/BE/service/JobConcurrencyAndCacheTest.java` (new)

**Estimated scope:** Medium (5 files)

---

### Task 7: Build Paginated Job Search API (`GET /api/v1/jobs/public` & `/jobs/{id}/public`)
**Description:** Mở rộng `JobRepository` kế thừa `JpaSpecificationExecutor<Job>`, tạo `JobSpecifications.java` (lọc từ khóa title/company, địa điểm, ngành, kinh nghiệm, workType, lương tối thiểu, remoteOnly) và `PageResponseDto<T>`. Thêm 2 endpoint public trong `JobController.java` + `PathConfig.java`: `GET /api/v1/jobs/public` (hỗ trợ `page`, `size` giới hạn tối đa 50, `sort`: `recent`, `salary-high`, `salary-low`, `company`) và `GET /api/v1/jobs/{id}/public` (trả `404` nếu không tồn tại). Tránh N+1 bằng `@EntityGraph(attributePaths = "company")`.

**Acceptance criteria:**
- [x] `GET /api/v1/jobs/public?page=0&size=20` chỉ trả 20 job kèm metadata phân trang (`content`, `page`, `size`, `totalElements`, `totalPages`, `hasNext`), không tải 1.000 job cùng lúc.
- [x] Các bộ lọc `q`, `location`, `category`, `experienceLevel`, `workType`, `salaryMin`, `remote`, `sort` hoạt động đúng đơn lẻ và kết hợp; `size > 50` bị chặn về 50.
- [x] `GET /api/v1/jobs/{id}/public` trả chi tiết 1 job hoặc HTTP `404` theo `ProblemDetail`.

**Verification:**
- [x] Tests pass: `cd JobPortal/BE; .\mvnw.cmd test -Dtest=JobSearchApiTest`
- [x] Build succeeds: `cd JobPortal/BE; .\mvnw.cmd verify`
- [x] Manual check: gọi `GET /api/v1/jobs/public?q=Java&remote=true&page=0&size=10` xác nhận JSON đúng và payload nhỏ gọn.

**Dependencies:** Task 6

**Files likely touched:**
- `JobPortal/BE/src/main/java/com/example/BE/repository/JobRepository.java`
- `JobPortal/BE/src/main/java/com/example/BE/job/spec/JobSpecifications.java` (new)
- `JobPortal/BE/src/main/java/com/example/BE/dto/PageResponseDto.java` (new)
- `JobPortal/BE/src/main/java/com/example/BE/job/service/impl/JobServiceImpl.java`
- `JobPortal/BE/src/main/java/com/example/BE/job/controller/JobController.java`
- `JobPortal/BE/src/main/java/com/example/BE/security/PathConfig.java`
- `JobPortal/BE/src/test/java/com/example/BE/controller/JobSearchApiTest.java` (new)

**Estimated scope:** Medium (split cleanly: add `JobSpecifications` + `PageResponseDto` + tests alongside endpoint wiring)

---

### Task 8: Wire Frontend `Jobs.jsx` to Server-Side Pagination & URL Filter Sync
**Description:** Thêm `FE/src/services/jobService.js` gọi `GET /api/v1/jobs/public` và `GET /api/v1/jobs/{id}/public`, cập nhật `api.js` và `PUBLIC_ENDPOINTS` trong `httpClient.js`. Sửa `Jobs.jsx` bỏ lọc client-side trên 1.000 job, dùng phân trang/sắp xếp từ server kèm debounce ô tìm kiếm và đồng bộ toàn bộ filter/page lên URL query params (`useSearchParams`). Sửa `JobDetail.jsx` gọi `GET /api/v1/jobs/{id}/public` khi truy cập trực tiếp bằng link.

**Acceptance criteria:**
- [x] Mở trang `/jobs` chỉ gọi `GET /api/v1/jobs/public?page=0&size=20` (không còn chờ `/companies/public` tải toàn bộ 1.000 job).
- [x] Chọn bộ lọc + chuyển trang cập nhật URL; copy/refresh URL giữ nguyên đúng kết quả lọc và trang hiện tại.
- [x] Mở thẳng `/jobs/12` tải đúng chi tiết job từ API và hiển thị trạng thái lỗi 404 gọn nếu ID không tồn tại.

**Verification:**
- [x] Build succeeds: `cd JobPortal/FE; npm run lint; npm run build`
- [x] Manual check: kiểm tra tab Network trong DevTools xác nhận chỉ 1 request `/jobs/public` dung lượng nhỏ khi mở `/jobs` và chuyển trang.

**Dependencies:** Task 7

**Files likely touched:**
- `JobPortal/FE/src/config/api.js`
- `JobPortal/FE/src/config/httpClient.js`
- `JobPortal/FE/src/services/jobService.js` (new)
- `JobPortal/FE/src/pages/Jobs.jsx`
- `JobPortal/FE/src/pages/JobDetail.jsx`

**Estimated scope:** Medium (5 files)

---

### Task 9: Write & Run k6 Before/After Performance Benchmark
**Description:** Viết script k6 `benchmarks/jobs-search.k6.js` so sánh hiệu năng giữa endpoint cũ (`GET /api/v1/companies/public` trả toàn bộ 30 công ty + 1.000 job) và endpoint mới (`GET /api/v1/jobs/public?page=0&size=20&category=Technology&sort=recent`). Chạy đo thực tế trên container BE local giới hạn `--memory=512m` để vừa lấy số liệu thật cho CV/README vừa xác minh bộ nhớ JVM ổn định.

**Acceptance criteria:**
- [x] `benchmarks/jobs-search.k6.js` chạy được với cả chế độ `old` và `new` (qua biến môi trường `MODE`).
- [x] `docs/benchmarks/job-search-results.md` ghi rõ môi trường đo, cấu hình VU/duration, bảng so sánh **Payload size**, **Latency p50/p95**, **Throughput (RPS)**, **RAM container (docker stats)** và **SQL query count**.
- [x] Toàn bộ số liệu lấy từ lần chạy thực tế (không bịa số).

**Verification:**
- [x] Manual check: chạy `k6 run -e MODE=old benchmarks/jobs-search.k6.js` và `k6 run -e MODE=new benchmarks/jobs-search.k6.js` (hoặc cài k6 qua Docker `grafana/k6`), lưu kết quả thực vào `docs/benchmarks/job-search-results.md`.

**Dependencies:** Task 7

**Files likely touched:**
- `benchmarks/jobs-search.k6.js` (new)
- `docs/benchmarks/job-search-results.md` (new)

**Estimated scope:** Small (2 files)

---

### Checkpoint 2: After Tasks 6–9 (Search Performance & Concurrency Gate)
- [x] `cd JobPortal/BE; .\mvnw.cmd verify` pass sạch.
- [x] `cd JobPortal/FE; npm run lint; npm run build` pass sạch.
- [x] Trang `/jobs` lọc, sắp xếp, phân trang server-side và share URL hoạt động mượt; payload giảm mạnh rõ rệt trên DevTools.
- [x] Có bảng số liệu benchmark k6 thật kèm RAM `--memory=512m` ổn định.
- [x] Review nhanh kết quả với người dùng trước khi sang Phase 3.

---

## Phase 3: Application Timeline, Transactional Outbox & Rate Limiting (Days 7–10)

### Task 10: Add Application Status History Schema & Timeline API
**Description:** Thêm migration `V5__add_status_history_and_outbox.sql` tạo 2 bảng `application_status_history` (lưu `application_id`, `from_status`, `to_status`, `note`, `changed_by`, `created_at`) và `outbox_events` (lưu `event_type`, `aggregate_id`, `payload_json`, `idempotency_key` UNIQUE, `status` `PENDING`/`PROCESSING`/`SENT`/`FAILED`, `attempts`, `next_retry_at`, `last_error`, timestamps), kèm entity và repository JPA. Thêm endpoint xem timeline `GET /api/v1/users/job-applications/{applicationId}/timeline/jobseeker` và `GET /api/v1/jobs/applications/{applicationId}/timeline/employer` (kiểm tra chặt quyền sở hữu).

**Acceptance criteria:**
- [x] `V5__add_status_history_and_outbox.sql` chạy sạch trên MySQL, có index `(status, next_retry_at)` trên `outbox_events` và index `(application_id, created_at)` trên `application_status_history`.
- [x] API timeline trả danh sách mốc trạng thái theo thứ tự thời gian; user không sở hữu đơn/job nhận HTTP `403`.
- [x] Seed V3 tương thích và không vỡ khi thêm bảng mới (không sửa lại V1–V4).

**Verification:**
- [x] Tests pass: `cd JobPortal/BE; .\mvnw.cmd test -Dtest=ApplicationTimelineApiTest`
- [x] Build succeeds: `cd JobPortal/BE; .\mvnw.cmd test-compile`
- [x] Manual check: gọi thử API timeline cho đơn ứng tuyển mẫu và kiểm tra `403` khi gọi chéo user. (Đã kiểm chứng qua MockMvc trên MySQL thật và smoke check trực tiếp trên `jobportal-backend` localhost:8082.)

**Dependencies:** Task 6

**Files likely touched:**
- `JobPortal/BE/src/main/resources/db/migration/V5__add_status_history_and_outbox.sql` (new)
- `JobPortal/BE/src/main/java/com/example/BE/entity/ApplicationStatusHistory.java` (new)
- `JobPortal/BE/src/main/java/com/example/BE/entity/OutboxEvent.java` (new)
- `JobPortal/BE/src/main/java/com/example/BE/repository/ApplicationStatusHistoryRepository.java` (new)
- `JobPortal/BE/src/main/java/com/example/BE/repository/OutboxEventRepository.java` (new)
- `JobPortal/BE/src/test/java/com/example/BE/controller/ApplicationTimelineApiTest.java` (new)

**Estimated scope:** Medium (6 small schema/entity/repo files — zero UI/worker logic mixed in)

---

### Task 11: Implement Transactional Outbox Publisher, Brevo Email Worker & Retry Logic
**Description:** Ghi nhận `ApplicationStatusHistory` và chèn `OutboxEvent` (kèm `idempotency_key`) trong cùng transaction `@Transactional` khi ứng viên nộp đơn (`UserServiceImpl.applyForJob`) hoặc Employer đổi trạng thái (`JobServiceImpl.updateJobApplication`). Tạo `OutboxRelayWorker` (`@Scheduled`, bật `@EnableScheduling`, batch tối đa 10 sự kiện) đọc các dòng `PENDING` tới hạn, gọi interface `EmailSender`: dùng `BrevoEmailSender` (Spring `RestClient` gọi Brevo v3 `/smtp/email`) khi có `BREVO_API_KEY`, và fallback sang `NoOpLogEmailSender` khi biến môi trường trống (local/CI). Khi gửi lỗi, tăng `attempts` và đẩy `next_retry_at` theo backoff; quá 5 lần đánh dấu `FAILED`.

**Acceptance criteria:**
- [x] Nộp đơn hoặc đổi trạng thái lưu đồng thời cả đơn ứng tuyển, dòng `application_status_history`, và dòng `outbox_events` trong 1 transaction (nếu lưu thất bại thì rollback cả 3).
- [x] Gửi email lỗi tạm thời không làm rollback thao tác apply/update và được retry với backoff; quá số lần tối đa chuyển `FAILED` và lưu `last_error` (không log API key hay nội dung nhạy cảm).
- [x] Chạy không có `BREVO_API_KEY` vẫn hoạt động mượt qua `NoOpLogEmailSender` (đánh dấu `SENT` và không văng exception); không trùng email nhờ `idempotency_key` unique.

**Verification:**
- [x] Tests pass: `cd JobPortal/BE; .\mvnw.cmd test -Dtest=OutboxRelayWorkerTest`
- [x] Build succeeds: `cd JobPortal/BE; .\mvnw.cmd verify`
- [x] Manual check: cấu hình `BREVO_API_KEY` + `BREVO_SENDER_EMAIL` thử nghiệm, đổi trạng thái 1 đơn ứng tuyển và xác nhận email vào inbox Gmail. (Đã có 2 dòng `SENT` id `94`, `95` cho đơn `84` trong `outbox_events`.)

**Dependencies:** Task 10

**Files likely touched:**
- `JobPortal/BE/src/main/java/com/example/BE/outbox/OutboxRelayWorker.java` (new)
- `JobPortal/BE/src/main/java/com/example/BE/outbox/EmailSender.java` (new)
- `JobPortal/BE/src/main/java/com/example/BE/outbox/BrevoEmailSender.java` (new)
- `JobPortal/BE/src/main/java/com/example/BE/user/service/impl/UserServiceImpl.java`
- `JobPortal/BE/src/main/java/com/example/BE/job/service/impl/JobServiceImpl.java`
- `JobPortal/BE/src/test/java/com/example/BE/outbox/OutboxRelayWorkerTest.java` (new)

**Estimated scope:** Medium (5–6 small focused files)

---

### Task 12: Add Bucket4j Rate Limiting on Auth, Apply & Status Update Endpoints
**Description:** Thêm thư viện `bucket4j-core` vào `pom.xml` và tạo `RateLimitFilter` (in-memory Caffeine/ConcurrentHashMap theo IP hoặc user email, có giới hạn kích thước map để không rò bộ nhớ trên 512MB RAM) gắn vào `JobPortalSecurityConfig.java`. Giới hạn các route nhạy cảm: `/api/v1/auth/**` (ví dụ 10 req/phút/IP), `POST /api/v1/users/job-applications/jobseeker` và `PATCH /api/v1/jobs/applications/employer` (ví dụ 5 req/phút/user) để chống brute-force và bảo vệ quota 300 email/ngày của Brevo.

**Acceptance criteria:**
- [x] Request trong ngưỡng đi qua bình thường và kèm header `X-Rate-Limit-Remaining`.
- [x] Request vượt ngưỡng trả HTTP `429 Too Many Requests` theo định dạng JSON có `message` và header `Retry-After`.
- [x] Bộ đếm bucket dùng cache có TTL/max-size (tránh tăng RAM vô hạn khi bị quét nhiều IP).

**Verification:**
- [x] Tests pass: `cd JobPortal/BE; .\mvnw.cmd test -Dtest=RateLimitFilterTest`
- [x] Build succeeds: `cd JobPortal/BE; .\mvnw.cmd test-compile`
- [x] Manual check: bắn liên tiếp 12 request sai mật khẩu vào `/api/v1/auth/login/public` xác nhận từ request 11 trả `429`. (Đã xác nhận qua Nginx `http://127.0.0.1/api/v1/auth/login/public`: request 1–10 trả `401` với `X-Rate-Limit-Remaining` từ `9` về `0`, request 11–12 trả `429` `application/problem+json` kèm `Retry-After`, `urn:jobportal:error:rate-limit-exceeded` và `message`.)

**Dependencies:** Task 1

**Files likely touched:**
- `JobPortal/BE/pom.xml`
- `JobPortal/BE/src/main/java/com/example/BE/security/filter/RateLimitFilter.java` (new)
- `JobPortal/BE/src/main/java/com/example/BE/security/JobPortalSecurityConfig.java`
- `JobPortal/BE/src/test/java/com/example/BE/security/RateLimitFilterTest.java` (new)

**Estimated scope:** Small (4 files)

---

### Task 13: Build Application Timeline UI for Job Seekers & Employers
**Description:** Bổ sung hàm lấy timeline vào `FE/src/config/api.js` và `FE/src/services/jobApplicationService.js`. Tạo component `ApplicationTimeline.jsx` hiển thị các mốc `PENDING -> REVIEWED -> SHORTLISTED -> INTERVIEWED -> OFFERED/REJECTED` kèm người cập nhật, ghi chú và thời gian (thiết kế sạch, không lạm dụng gradient hoặc viền mỏng một cạnh). Nhúng vào `AppliedJobs.jsx` (Job Seeker xem hành trình đơn) và `JobApplicants.jsx` (Employer xem/cập nhật xong tự refresh timeline).

**Acceptance criteria:**
- [x] Job Seeker bấm "Xem tiến trình" trên 1 đơn trong `AppliedJobs.jsx` thấy đủ các mốc lịch sử theo thứ tự.
- [x] Employer đổi trạng thái ứng viên trong `JobApplicants.jsx` thấy mốc mới xuất hiện ngay trong timeline sau khi API thành công.
- [x] Giao diện giữ đúng dark/light theme hiện có của app và không lỗi ESLint.

**Verification:**
- [x] Build succeeds: `cd JobPortal/FE; npm run lint; npm run build`
- [x] Manual check: đăng nhập Employer đổi trạng thái đơn -> đăng nhập Job Seeker xác nhận thấy mốc trạng thái mới trên timeline. (Đã kiểm chứng E2E qua proxy Nginx với `applicationId=202`, `jobId=121`: `john@gmail.com` thấy mốc `PENDING`, sau khi `sanjana@gmail.com` đổi sang `IN_REVIEW` cả 2 endpoint timeline Employer và Job Seeker đều trả đủ 2 mốc đúng thứ tự; bundle FE phục vụ `index-DnvxE2K3.js` chứa cả 2 endpoint timeline.)

**Dependencies:** Task 10

**Files likely touched:**
- `JobPortal/FE/src/config/api.js`
- `JobPortal/FE/src/services/jobApplicationService.js`
- `JobPortal/FE/src/components/ApplicationTimeline.jsx` (new)
- `JobPortal/FE/src/pages/AppliedJobs.jsx`
- `JobPortal/FE/src/pages/JobApplicants.jsx`

**Estimated scope:** Medium (5 files)

---

### Checkpoint 3: After Tasks 10–13 (Async Workflow & Rate Limit Gate)
- [x] `cd JobPortal/BE; .\mvnw.cmd verify` pass sạch (gồm `ApplicationTimelineApiTest`, `OutboxRelayWorkerTest`, `RateLimitFilterTest`). (Chạy qua `npm run check`: `117/117` test pass, `0` lỗi Checkstyle, JaCoCo `LINE` `1144/1208` = `94.7%`.)
- [x] `cd JobPortal/FE; npm run lint; npm run build` pass sạch. (Chạy qua `npm run check`: Prettier clean, ESLint `0` lỗi/`0` cảnh báo, Vite build `4.23s`.)
- [x] Luồng đầu-cuối chạy trọn vẹn: Job Seeker apply -> có dòng `PENDING` trong timeline & `outbox_events` -> worker gửi email (hoặc log qua `NoOpLogEmailSender`) -> Employer đổi trạng thái -> Timeline & email cập nhật đúng. (Kiểm chứng qua Nginx proxy với `NoOpLogEmailSender` cho `applicationId=202`: outbox `348`/`349` đạt `SENT`, timeline cả 2 vai trò trả đủ `PENDING` -> `IN_REVIEW`; đã dọn dữ liệu test.)
- [x] Bắn vượt ngưỡng trả HTTP `429`. (Request 1–10 trả `401` với `X-Rate-Limit-Remaining` giảm `9` -> `0`; request 11–12 trả `429` `application/problem+json` kèm `Retry-After`.)

---

## Phase 4: Recruiter 60s Experience, CI/CD Hardening & Zero-Cost Live Deploy (Days 11–13)

### Task 14: Add 1-Click Demo Login, Cold-Start UX & Live `/system-status` Page
**Description:** Bật `.recordStats()` trong `CaffeineCacheConfig.java`, tạo endpoint public nhẹ `GET /api/v1/system/status/public` trả về trạng thái DB (`UP`/`DOWN`), thống kê hit rate của các cache Caffeine (`jobs`, `companies`, `public-companies`, `roles`), và đếm trạng thái bảng `outbox_events` (`PENDING`/`SENT`/`FAILED`) — không lộ secret hay thông tin hạ tầng nhạy cảm. Trên FE, nâng cấp `Login.jsx` thành nút **Đăng nhập nhanh 1-click** cho 3 tài khoản demo (khớp seed `V3`), tăng Axios timeout cho cold-start Render + hiển thị banner nhỏ khi request chờ > 3 giây (*"Server demo đang thức dậy (~30–60 giây)..."*), và thêm route công khai `/system-status`.

**Acceptance criteria:**
- [x] HR/Tech Lead bấm 1 nút trên `Login.jsx` tự điền và đăng nhập thẳng vào đúng role (Job Seeker / Employer / Admin).
- [x] Trang `/system-status` hiển thị live trạng thái DB, tỉ lệ hit cache Caffeine và thống kê Outbox events; dữ liệu cập nhật sau khi gọi vài request `/jobs/public`.
- [x] Khi API phản hồi chậm hơn 3 giây (lúc Render thức dậy), FE hiển thị thông báo cold-start gọn gàng và biến mất khi có phản hồi.

**Verification:**
- [x] Tests pass: `cd JobPortal/BE; .\mvnw.cmd test -Dtest=SystemStatusControllerTest` (4/4 test pass; `npm run check:quick` pass 99/99 unit/MockMvc test, Spotless, Checkstyle, gitleaks).
- [x] Build succeeds: `cd JobPortal/FE; npm run lint; npm run build` (Prettier sạch, ESLint `0` lỗi/`0` cảnh báo, Vite build `5.17s`).
- [x] Manual check: thử đăng nhập 1-click cả 3 role và mở `/system-status` xác nhận thông số khớp thực tế. (Đã kiểm chứng runtime qua Nginx `http://127.0.0.1`: 3 tài khoản demo `john@gmail.com`/`sanjana@gmail.com`/`admin@gmail.com` trả HTTP `200` đúng vai trò kèm JWT và `X-Request-Id`; `/api/v1/system/status/public` tăng `jobs` cache từ `0/0 (0.0)` lên `1/1 hit/miss (0.5, 2 reqs, 1 entry)` sau 2 lần gọi `/jobs/public?page=0&size=20&q=Java`; SPA `/system-status` và `/login` trả `200`, bundle `index-Ph6Z05Ss.js` chứa `/system/status/public`, `Quick 1-Click Demo Login`, `Demo server is waking up`.)

**Dependencies:** Tasks 5, 11

**Files likely touched:**
- `JobPortal/BE/src/main/java/com/example/BE/cache/CaffeineCacheConfig.java`
- `JobPortal/BE/src/main/java/com/example/BE/system/SystemStatusController.java` (new)
- `JobPortal/BE/src/main/java/com/example/BE/security/PathConfig.java`
- `JobPortal/FE/src/pages/Login.jsx`
- `JobPortal/FE/src/pages/SystemStatus.jsx` (new)
- `JobPortal/FE/src/App.jsx`

**Estimated scope:** Medium (split small if needed; 6 small files, low risk)

---

### Task 15: Add Correlation ID Logging, 512MB Prod Tuning & CI/CD Security/Deploy Pipeline
**Description:** Thêm `CorrelationIdFilter` (gắn `X-Request-Id` vào MDC và response header) kèm cấu hình `application-prod.properties` tối ưu cho Render Free 512MB RAM + TiDB Cloud Serverless (`spring.jpa.show-sql=false`, `spring.datasource.hikari.maximum-pool-size=5`, structured JSON log Spring Boot/pattern chứa `requestId`, tắt OTLP export mặc định khi không có collector). Tinh chỉnh `BE/Dockerfile` (`-XX:MaxRAMPercentage=65.0`). Nâng cấp `.github/workflows/ci.yml` thêm **JaCoCo** coverage artifact và `.github/workflows/publish-image.yml` thêm bước quét lỗ hổng **Trivy** (chặn/báo cáo CRITICAL), gọi **Render Deploy Hook** (`secrets.RENDER_DEPLOY_HOOK_URL`) sau khi push image, và chạy bước smoke test `/actuator/health`.

**Acceptance criteria:**
- [x] Mọi response API trả header `X-Request-Id` và log dòng xử lý có chứa đúng ID đó (không emoji trong log).
- [x] Chạy container BE với `SPRING_PROFILES_ACTIVE=prod` và `--memory=512m` khởi động sạch, không còn spam log SQL hay lỗi kết nối OTLP port 4318. (Đã chạy `jobportal-prod-test`: `Memory=536870912`, `284.3MiB / 512MiB` (`55.53%`), `OOMKilled=false`, JSON log 1 dòng chứa `requestId`, `sqlHits=0`, `otlpHits=0`.)
- [x] `ci.yml` xuất báo cáo JaCoCo; `publish-image.yml` chạy Trivy scan và chỉ trigger Render Deploy Hook khi build/push thành công (bỏ qua an toàn nếu chưa cài secret).

**Verification:**
- [x] Tests pass: `cd JobPortal/BE; .\mvnw.cmd verify` (kiểm tra report JaCoCo tại `target/site/jacoco/index.html`). (Chạy qua `npm run check`: `125/125` test pass gồm 5 lớp `@Tag("integration")` trên MySQL 8.4 thật, Spotless/Checkstyle/gitleaks/Prettier/ESLint/Vite build pass, JaCoCo `LINE` `1224/1289` = `94.96%`, `target/site/jacoco/index.html` đã sinh.)
- [x] Build succeeds: `docker build -t jobportal-backend:prod-test JobPortal/BE` (Build thành công `jobportal-backend:prod-test`.)
- [x] Manual check: chạy `docker run --rm --memory=512m` kèm `-e SPRING_PROFILES_ACTIVE=prod` và kiểm tra `X-Request-Id` bằng `curl -i`. (Chạy bằng Compose override `mem_limit: 512m` để không chạm `.env`: `GET /api/v1/system/status/public` trả `200` kèm `X-Request-Id` UUID và echo `prod-smoke-01`; `GET /api/v1/companies/admin` trả `401` kèm `X-Request-Id`; `LOG_STATS sqlHits=0 otlpHits=0 traceHits=1`.)

**Dependencies:** Tasks 11, 14

**Files likely touched:**
- `JobPortal/BE/src/main/java/com/example/BE/logging/CorrelationIdFilter.java` (new)
- `JobPortal/BE/src/main/resources/application-prod.properties` (new)
- `JobPortal/BE/Dockerfile`
- `.github/workflows/ci.yml`
- `.github/workflows/publish-image.yml`

**Estimated scope:** Medium (5 files)

---

### Task 16: Configure Vercel/Render/TiDB/Brevo Live Deploy, ADRs & Portfolio README
**Description:** Thêm `JobPortal/FE/vercel.json` (SPA rewrite về `/index.html` để refresh `/jobs/12` hoặc `/system-status` trên Vercel không bị 404). Viết 2 tài liệu **ADR** ngắn gọn (`docs/adr/001-transactional-outbox-over-kafka.md`, `docs/adr/002-caffeine-and-tidb-within-512mb-free-tier.md`). Cập nhật `README.md` ngắn gọn, súc tích: đưa link Live Demo, thông tin 3 nút demo, sơ đồ kiến trúc Outbox/Deploy 0 đồng, bảng benchmark k6 Trước/Sau và liên kết ADR lên đầu; kiểm tra thực tế sau khi deploy live lên Vercel + Render Free + TiDB Cloud Serverless + Brevo.

**Acceptance criteria:**
- [x] `JobPortal/FE/vercel.json` xử lý SPA rewrite đúng (refresh trang con trên Vercel trả `200`, không `404`). (cấu hình rewrite `/(.*)` -> `/index.html`, đã kiểm tra cú pháp JSON)
- [x] Có đủ 2 ADR ngắn rõ bối cảnh, lựa chọn và đánh đổi; `README.md` gọn gàng (dưới ~250 dòng), có link Live Demo, bảng k6 thật và hướng dẫn chạy Docker Compose 3 bước. (đã điền URL thật Vercel `https://job-portal-fe-sooty.vercel.app` và Render `https://jobportal-backend-19ob.onrender.com`)
- [ ] Live smoke test pass trên URL thật: mở `/jobs`, lọc & refresh URL, đăng nhập 1-click cả 3 vai trò, thử apply/đổi trạng thái xem Timeline + Email, mở `/system-status` xác nhận `UP`. (đã pass live trên Vercel + Render + TiDB: SPA rewrite 200 cho `/`, `/jobs`, `/jobs/12`, `/system-status`, `/login`; CORS hợp lệ; 114 job Technology phân trang; đăng nhập 3 vai trò demo + Timeline; DB UP 14ms; chờ người dùng xác nhận thêm luồng ghi/email Brevo nếu bật)

**Verification:**
- [ ] Manual check: kiểm tra mục Billing trên Render (`$0` Free instance), TiDB Cloud Serverless (Free tier) và Vercel sau khi deploy; gọi `curl https://<render-url>/actuator/health` trả `{"status":"UP"}`. (đã xác nhận `GET https://jobportal-backend-19ob.onrender.com/actuator/health` trả `200` `{"status":"UP"}`; chờ người dùng xác nhận Billing `$0` trên Render/TiDB/Vercel và cấu hình Bước 5 GitHub Secrets)

**Dependencies:** Tasks 9, 14, 15

**Files likely touched:**
- `JobPortal/FE/vercel.json` (new)
- `docs/adr/001-transactional-outbox-over-kafka.md` (new)
- `docs/adr/002-caffeine-and-tidb-within-512mb-free-tier.md` (new)
- `README.md`

**Estimated scope:** Small (4 files)

---

### Checkpoint 4: After Tasks 14–16 (Production Launch & Portfolio Gate)
- [ ] GitHub Actions `ci.yml` và `publish-image.yml` đều chạy xanh trên branch `main` (có JaCoCo + Trivy).
- [ ] Link Live Demo trên Vercel hoạt động đầy đủ: cold-start notice, đăng nhập 1-click 3 vai trò, lọc 1.000 job phân trang, Timeline + gửi Email thật, trang `/system-status`.
- [ ] Kiểm tra bảo mật cuối: không có `.env`, secret, hay API key Brevo/JWT lọt vào git history; Render đang chọn đúng instance **Free ($0/mo)**.
- [ ] Hoàn tất cập nhật link Live Demo + 2–3 gạch đầu dòng có số liệu k6 thật vào CV.
