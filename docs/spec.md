# Đặc tả sản phẩm Job Portal (Trạng thái hiện tại)

Tài liệu này là nguồn chuẩn duy nhất mô tả kiến trúc, nghiệp vụ, API, bảo mật, dữ liệu và hạ tầng đang tồn tại trong mã nguồn hiện tại của Job Portal.

## 1. Tổng quan & Bài toán

Job Portal là nền tảng tuyển dụng full-stack kết nối 3 vai trò: Ứng viên (`ROLE_JOB_SEEKER`), Nhà tuyển dụng (`ROLE_EMPLOYER`) và Quản trị viên (`ROLE_ADMIN`).

**Bài toán (Problem Statement):** Nâng cấp Job Portal từ một ứng dụng tuyển dụng CRUD chạy cục bộ (từng tồn tại lỗ hổng phân quyền, điểm nghẽn tải toàn bộ 1.000 tin tuyển dụng trong một lần gọi, thiếu theo dõi lịch sử trạng thái đơn ứng tuyển và gửi thông báo bất đồng bộ) thành một sản phẩm full-stack có chiều sâu Backend và DevOps, vận hành ổn định trong giới hạn tài nguyên nhỏ (container 512MB RAM), sẵn sàng đóng gói container và triển khai thực tế.

## 2. Kiến trúc & Công nghệ hiện tại

Hệ thống được tổ chức theo mô hình Modular Monolith gồm 2 thành phần chính:

- **Backend (`JobPortal/BE`):** Java 17, Spring Boot 3.2.4, Spring Web, Spring Security (Stateless JWT qua JJWT 0.12.5, BCrypt), Spring Data JPA (Hibernate `MySQL8Dialect`, `spring.jpa.hibernate.ddl-auto=none`), MySQL 8.4, Flyway (`V1`–`V5`), Spring Cache + Caffeine, Bucket4j 8.23.0 + Caffeine, Spring AOP, Spring Validation, Springdoc OpenAPI/Swagger 2.5.0, Spring Boot Actuator (`health`, `info`). Cổng mặc định `8082` (hỗ trợ `${PORT:8082}` và cấu hình `application-prod.properties` tối ưu 512MB RAM / TiDB Cloud Serverless: `show-sql=false`, HikariCP `maximum-pool-size=5`, Tomcat `threads.max=25`, tắt OTLP export mặc định, structured JSON log 1 dòng chứa `requestId`, hạ log `LoggingAndPerformanceAspect` xuống `WARN`).
- **Frontend (`JobPortal/FE`):** React 19, Vite 7.1, React Router v7, Tailwind CSS v4, Axios (`src/config/httpClient.js`, timeout 65 giây để chờ cold-start Render Free, hiển thị banner thông báo khi request chờ > 3 giây, gắn `Authorization: Bearer <token>` từ `localStorage`), Nginx reverse proxy (chuyển `/api/` sang `http://backend:8082`, endpoint `/health` trả `200 UP`, fallback SPA về `/index.html`).

## 3. Vai trò người dùng & Luồng nghiệp vụ hiện tại

### 3.1. Khách công khai (Public)
- Duyệt trang chủ (`/`).
- Tìm kiếm, lọc, sắp xếp và phân trang việc làm phía server (`/jobs`): mặc định 20 job/trang, đồng bộ bộ lọc lên URL query params (`q`, `location`, `category`, `experienceLevel`, `workType`, `salaryMin`, `remote`, `sort`, `page`), debounce 350ms cho 3 ô nhập (`q`, `location`, `salaryMin`), hỗ trợ tham số cũ `?search=` và `?company=` bằng cách chuẩn hóa sang `?q=`.
- Xem chi tiết việc làm (`/jobs/:id`) qua `GET /api/v1/jobs/{id}/public`; chỉ hiển thị tin khác trạng thái `DRAFT`. Khi Employer mở từ `/employer/jobs`, màn hình giữ `location.state.job` để xem trực tiếp cả tin `DRAFT`.
- Xem danh sách công ty (`/companies`) và chi tiết công ty (`/companies/:id`).
- Đăng ký tài khoản `ROLE_JOB_SEEKER` (`/register`), có kiểm tra trùng email và số điện thoại qua `RegisterValidationAspect`.
- Đăng nhập (`/login`), tích hợp khung **Quick 1-Click Demo Login** (bấm 1 lần tự điền và đăng nhập thẳng cho 3 tài khoản demo `john@gmail.com`, `sanjana@gmail.com`, `admin@gmail.com` khớp seed `V3`, tự điều hướng về trang mặc định theo vai trò nếu không có `location.state.from`).
- Xem trang trạng thái vận hành trực tiếp (`/system-status`) gồm trạng thái kết nối và độ trễ DB, chỉ số hit rate/entries của 4 vùng cache Caffeine và số lượng sự kiện `outbox_events` theo trạng thái.
- Gửi tin nhắn liên hệ (`/contact`).
- Chuyển đổi giao diện sáng/tối (`ThemeContext`).

### 3.2. Ứng viên (`ROLE_JOB_SEEKER`)
- Tạo và cập nhật hồ sơ cá nhân (`/profile`) dạng `multipart/form-data`, upload/xem ảnh đại diện và upload/tải xuống CV (lưu dạng `MEDIUMBLOB` trong bảng `profiles`).
- Lưu, bỏ lưu và xem danh sách việc làm đã lưu (`/saved-jobs`).
- Nộp đơn ứng tuyển kèm `coverLetter`:
  - Chặn job không ở trạng thái `ACTIVE`, chặn job đã quá `application_deadline`, chặn nộp trùng (`UNIQUE (user_id, job_id)`).
  - Chạy `UPDATE` atomic tăng `applications_count` trước khi `INSERT` đơn ứng tuyển để giữ thứ tự khóa dòng `jobs`, tránh deadlock InnoDB.
  - Trong cùng `@Transactional`, ghi `job_applications`, mốc đầu `PENDING` vào `application_status_history` và sự kiện `APPLICATION_SUBMITTED` vào `outbox_events`.
- Rút đơn ứng tuyển: giảm `applications_count` bằng `UPDATE` atomic trước khi xóa dòng `job_applications` (cùng thứ tự khóa với nộp đơn); xóa đơn sẽ tự động cascade xóa `application_status_history`.
- Xem danh sách đơn đã nộp (`/applied-jobs`) và mở/đóng `ApplicationTimeline` để xem lịch sử trạng thái của chính đơn mình qua `GET /api/v1/users/job-applications/{applicationId}/timeline/jobseeker` (kiểm tra quyền sở hữu theo `user_id`).

### 3.3. Nhà tuyển dụng (`ROLE_EMPLOYER`)
- Mọi thao tác nghiệp vụ của nhà tuyển dụng yêu cầu tài khoản đã được gắn `company_id` (nếu chưa gắn công ty sẽ trả `403`).
- Tạo tin tuyển dụng mới (`/post-job`): gán trạng thái mặc định `DRAFT`, `applications_count = 0`, gán `company` theo tài khoản đang đăng nhập và xóa cache `public-companies`, `jobs`.
- Xem danh sách tin tuyển dụng của công ty (`/employer/jobs`), cập nhật trạng thái tin (`ACTIVE`, `CLOSED`, `DRAFT`) có kiểm tra quyền sở hữu công ty và xóa cache `public-companies`, `jobs`.
- Xem danh sách ứng viên theo tin (`/job-applicants/:jobId`) và cập nhật trạng thái đơn (`PENDING`, `IN_REVIEW`, `INTERVIEW`, `HIRED`, `REJECTED`) cùng ghi chú nội bộ (`notes`) có kiểm tra quyền sở hữu công ty (chống BOLA/IDOR).
- Khi cập nhật đơn thành công, trong cùng `@Transactional` ghi mốc mới vào `application_status_history` và sự kiện `APPLICATION_STATUS_UPDATED` vào `outbox_events`.
- Xem và mở/đóng `ApplicationTimeline` trên `/job-applicants/:jobId` qua `GET /api/v1/jobs/applications/{applicationId}/timeline/employer` (kiểm tra quyền sở hữu theo `company_id`); sau khi cập nhật trạng thái đơn thành công, giao diện tự động mở và tải lại timeline ngay.

### 3.4. Quản trị viên (`ROLE_ADMIN`)
- Truy cập bảng điều khiển (`/admin`).
- Quản lý công ty (`/admin/companies`): xem toàn bộ danh sách, tạo mới, cập nhật và xóa công ty (mọi thao tác ghi xóa cache `companies` và `public-companies`).
- Quản lý nhà tuyển dụng (`/admin/employers`): tìm người dùng theo email, nâng quyền lên `ROLE_EMPLOYER` (chặn đổi quyền tài khoản `ROLE_ADMIN`), gắn công ty cho nhà tuyển dụng.
- Quản lý tin nhắn liên hệ (`/admin/contact-messages`): xem danh sách tin trạng thái `NEW`, hỗ trợ sắp xếp, phân trang và chuyển trạng thái sang `CLOSED`.

## 4. Danh mục REST API hiện có

### 4.1. Auth (`/api/v1/auth`)
| Method | Endpoint | Quyền | Mô tả |
| --- | --- | --- | --- |
| POST | `/api/v1/auth/login/public` | Public | Đăng nhập email/mật khẩu, trả `{ message, userDto, jwt }` |
| POST | `/api/v1/auth/register/public` | Public | Đăng ký tài khoản `ROLE_JOB_SEEKER` |

### 4.2. Companies (`/api/v1/companies`)
| Method | Endpoint | Quyền | Mô tả |
| --- | --- | --- | --- |
| GET | `/api/v1/companies/public` | Public | Danh sách công ty kèm các tin `ACTIVE` (cache `public-companies`) |
| GET | `/api/v1/companies/admin` | `ROLE_ADMIN` | Danh sách toàn bộ công ty cho quản trị (cache `companies`) |
| POST | `/api/v1/companies/admin` | `ROLE_ADMIN` | Tạo công ty mới |
| PUT | `/api/v1/companies/{id}/admin` | `ROLE_ADMIN` | Cập nhật thông tin công ty |
| DELETE | `/api/v1/companies/{id}/admin` | `ROLE_ADMIN` | Xóa công ty theo ID |

### 4.3. Jobs (`/api/v1/jobs`)
| Method | Endpoint | Quyền | Mô tả |
| --- | --- | --- | --- |
| GET | `/api/v1/jobs/public` | Public | Tìm kiếm và phân trang tin `ACTIVE` (cache `jobs`). Query params: `q`, `location`, `category`, `experienceLevel`, `workType`, `salaryMin`, `remote`, `page` (mặc định `0`), `size` (mặc định `20`, tối đa `50`), `sort` (`recent` \| `salary-high` \| `salary-low` \| `company`) |
| GET | `/api/v1/jobs/{id}/public` | Public | Chi tiết tin công khai; trả `404` nếu không tồn tại hoặc đang ở `DRAFT` |
| GET | `/api/v1/jobs/employer` | `ROLE_EMPLOYER` | Danh sách tin của công ty nhà tuyển dụng |
| POST | `/api/v1/jobs/employer` | `ROLE_EMPLOYER` | Tạo tin tuyển dụng mới (`DRAFT`) |
| PATCH | `/api/v1/jobs/{jobId}/status/employer` | `ROLE_EMPLOYER` | Đổi trạng thái tin (`ACTIVE`, `CLOSED`, `DRAFT`) |
| GET | `/api/v1/jobs/applications/{jobId}/employer` | `ROLE_EMPLOYER` | Danh sách đơn ứng tuyển của một tin thuộc công ty mình |
| PATCH | `/api/v1/jobs/applications/employer` | `ROLE_EMPLOYER` | Cập nhật trạng thái và ghi chú đơn ứng tuyển, ghi lịch sử và outbox |
| GET | `/api/v1/jobs/applications/{applicationId}/timeline/employer` | `ROLE_EMPLOYER` | Lịch sử trạng thái của đơn thuộc tin của công ty mình |

### 4.4. Users (`/api/v1/users`)
| Method | Endpoint | Quyền | Mô tả |
| --- | --- | --- | --- |
| GET | `/api/v1/users/search/admin` | `ROLE_ADMIN` | Tìm người dùng theo query param `email` |
| PATCH | `/api/v1/users/{userId}/role/employer/admin` | `ROLE_ADMIN` | Nâng quyền người dùng lên `ROLE_EMPLOYER` |
| PATCH | `/api/v1/users/{userId}/company/{companyId}/admin` | `ROLE_ADMIN` | Gắn công ty cho người dùng |
| PUT | `/api/v1/users/profile/jobseeker` | `ROLE_JOB_SEEKER` | Tạo/cập nhật hồ sơ (`multipart/form-data`: `profile`, `profilePicture`, `resume`) |
| GET | `/api/v1/users/profile/jobseeker` | `ROLE_JOB_SEEKER` | Lấy thông tin hồ sơ |
| GET | `/api/v1/users/profile/picture/jobseeker` | `ROLE_JOB_SEEKER` | Lấy ảnh đại diện dạng byte stream |
| GET | `/api/v1/users/profile/resume/jobseeker` | `ROLE_JOB_SEEKER` | Tải file CV dạng attachment |
| POST | `/api/v1/users/saved-jobs/{jobId}/jobseeker` | `ROLE_JOB_SEEKER` | Lưu việc làm |
| DELETE | `/api/v1/users/saved-jobs/{jobId}/jobseeker` | `ROLE_JOB_SEEKER` | Bỏ lưu việc làm |
| GET | `/api/v1/users/saved-jobs/jobseeker` | `ROLE_JOB_SEEKER` | Danh sách việc làm đã lưu |
| POST | `/api/v1/users/job-applications/jobseeker` | `ROLE_JOB_SEEKER` | Nộp đơn ứng tuyển, ghi lịch sử và outbox |
| DELETE | `/api/v1/users/job-applications/{jobId}/jobseeker` | `ROLE_JOB_SEEKER` | Rút đơn ứng tuyển |
| GET | `/api/v1/users/job-applications/jobseeker` | `ROLE_JOB_SEEKER` | Danh sách đơn đã nộp |
| GET | `/api/v1/users/job-applications/{applicationId}/timeline/jobseeker` | `ROLE_JOB_SEEKER` | Lịch sử trạng thái của đơn thuộc ứng viên đang đăng nhập |

### 4.5. Contacts (`/api/v1/contacts`)
| Method | Endpoint | Quyền | Mô tả |
| --- | --- | --- | --- |
| POST | `/api/v1/contacts/public` | Public | Gửi tin nhắn liên hệ mới |
| GET | `/api/v1/contacts?status=...` | Authenticated | Trả chuỗi phản hồi kiểm tra tham số `status` (tối thiểu 4 ký tự) |
| GET | `/api/v1/contacts/admin` | `ROLE_ADMIN` | Danh sách tin liên hệ trạng thái `NEW` |
| GET | `/api/v1/contacts/sort/admin` | `ROLE_ADMIN` | Danh sách tin `NEW` có sắp xếp (`sortBy`, `sortDir`) |
| GET | `/api/v1/contacts/page/admin` | `ROLE_ADMIN` | Danh sách tin `NEW` có phân trang và sắp xếp (`pageNumber`, `pageSize`, `sortBy`, `sortDir`) |
| PATCH | `/api/v1/contacts/{id}/status/admin` | `ROLE_ADMIN` | Đóng tin liên hệ (`CLOSED`) |

### 4.6. System (`/api/v1/system`)
| Method | Endpoint | Quyền | Mô tả |
| --- | --- | --- | --- |
| GET | `/api/v1/system/status/public` | Public | Trả trạng thái DB (`UP`/`DOWN`, `responseTimeMs`), thống kê hit rate của 4 cache Caffeine (`jobs`, `companies`, `public-companies`, `roles`), số lượng `outbox_events` gom theo trạng thái (`PENDING`, `PROCESSING`, `SENT`, `FAILED`, `total`) và `checkedAt`. Trả HTTP `200` với `Cache-Control: no-store` cả khi DB lỗi (lúc đó `status: "DOWN"`, `outbox: null`, không lộ chi tiết/URL DB). |

### 4.7. Tài liệu API & Actuator (Public)
- Swagger/OpenAPI: `/swagger-ui/**`, `/v3/api-docs/**`, `/swagger-ui.html`, `/webjars/**`.
- Actuator: `/actuator/health`, `/actuator/health/**`, `/actuator/info` (`show-details=never`).

## 5. Bảo mật, Phân quyền, Giới hạn tần suất & Chuẩn hóa lỗi

- **Xác thực Stateless JWT:** `SessionCreationPolicy.STATELESS`, tắt CSRF, `formLogin` và `httpBasic`. Token gửi qua header `Authorization: Bearer <token>`, ký HMAC-SHA bằng `JWT_SECRET`. Thời hạn token đọc từ `jwt.expiration.hours` trong `jwt.properties` (24 giờ). `JobPortalUsernamePwdAuthenticationProvider` xác thực email và mật khẩu BCrypt.
- **Lọc JWT (`JwtTokenValidatorFilter`):** Bỏ qua `publicPaths`; chặn sớm header không bắt đầu bằng `Bearer ` hoặc token rỗng; fail-closed khi thiếu `JWT_SECRET`; trả HTTP `401` JSON sạch khi token thiếu, sai chữ ký, thiếu claim (`email`, `roles`) hoặc hết hạn.
- **Thứ tự luật phân quyền (`JobPortalSecurityConfig` + `PathConfig`):**
  1. `DispatcherType.ERROR` (`permitAll`) để tránh che lỗi 404/500 thành 401.
  2. `publicPaths` (`permitAll`).
  3. `adminPaths` (`hasRole("ADMIN")`).
  4. `employerPaths` (`hasRole("EMPLOYER")`).
  5. `jobseekerPaths` (`hasRole("JOB_SEEKER")`).
  6. `securePath` (`/api/**` yêu cầu `authenticated()`).
  7. `anyRequest().authenticated()`.
- **Kiểm soát sở hữu dữ liệu (BOLA/IDOR):**
  - `JobServiceImpl`: kiểm tra `company_id` của Employer khi đổi trạng thái tin, xem danh sách ứng viên, cập nhật đơn và xem timeline ứng viên.
  - `UserServiceImpl`: kiểm tra `user_id` của Job Seeker khi xem timeline đơn ứng tuyển.
- **Giới hạn tần suất (`RateLimitFilter`):** Chạy sau `JwtTokenValidatorFilter`, bỏ qua request `OPTIONS`, bật/tắt bằng `RATE_LIMIT_ENABLED` (mặc định `true`). Bucket lưu trong Caffeine cache giới hạn `rate-limit.cache.max-size=10000`, `rate-limit.cache.expire-minutes=10`:
  - `/api/v1/auth` và `/api/v1/auth/**`: giới hạn theo IP (`request.getRemoteAddr()` kết hợp `server.forward-headers-strategy=framework`), mặc định `10` req/phút (`RATE_LIMIT_AUTH_RPM`).
  - `POST /api/v1/users/job-applications/jobseeker`: giới hạn theo email user đã xác thực (fallback IP), mặc định `5` req/phút (`RATE_LIMIT_APPLY_RPM`).
  - `PATCH /api/v1/jobs/applications/employer`: giới hạn theo email user đã xác thực (fallback IP), mặc định `5` req/phút (`RATE_LIMIT_STATUS_UPDATE_RPM`).
  - Phản hồi hợp lệ gắn header `X-Rate-Limit-Remaining`. Khi vượt ngưỡng trả HTTP `429` (`application/problem+json`, `type: urn:jobportal:error:rate-limit-exceeded`, header `Retry-After`, kèm trường `message` và `retryAfterSeconds`).
- **Chuẩn hóa lỗi (`GlobalExceptionHandler`):** Trả RFC 7807 `ProblemDetail` (`application/problem+json`) gồm `type` (`urn:jobportal:error:<slug>`), `title`, `status`, `detail`, `instance`, `message` (giữ tương thích cho FE đọc `error.response.data?.message`), `timestamp` và `errors` (khi lỗi validation):
  - `404`: `ResourceNotFoundException`, `EntityNotFoundException`.
  - `403`: `ForbiddenOperationException`, `AccessDeniedException`.
  - `409`: `ConflictException`, `RegistrationValidationException`.
  - `400`: `BadRequestException`, `IllegalArgumentException`, malformed request (`HttpMessageNotReadableException`, `JsonProcessingException`, `MethodArgumentTypeMismatchException`, `MissingServletRequestParameterException`), validation (`MethodArgumentNotValidException`, `HandlerMethodValidationException`).
  - `500`: `Exception` chung, trả thông điệp an toàn, không lộ stack trace hay chi tiết DB.
- **Correlation ID (`CorrelationIdFilter`):** Đăng ký qua `FilterRegistrationBean` chạy trước Spring Security (`Ordered.HIGHEST_PRECEDENCE + 1`, url `/*`, không gắn `@Component` để tránh đăng ký trùng hoặc bị AOP proxy). Đọc header `X-Request-Id` nếu khớp whitelist `^[A-Za-z0-9._-]{1,64}$` (ngược lại sinh UUID mới chống log injection), gắn vào MDC `requestId` và response header `X-Request-Id` trước khi vào chain để cả lỗi `401`/`403`/`429` đều có mã truy vết; ghi 1 dòng access log ASCII (`HTTP <method> <uri> status=<code> durationMs=<ms>`) và xóa MDC trong `finally`. `logging.pattern.console` trong `application.properties` in `[%X{requestId:--}]`, còn `application-prod.properties` xuất JSON 1 dòng chứa `requestId`.
- **CORS:** Cấu hình qua `APP_CORS_ALLOWED_ORIGINS` (mặc định `http://localhost:5173`), cho phép credentials, `allowed-methods=*`, `allowed-headers=*`, `exposed-headers` gồm `X-Request-Id`, `X-Rate-Limit-Remaining`, `Retry-After`, `max-age=3600`.

## 6. Cơ sở dữ liệu & Flyway Migrations (`V1`–`V5`)

Schema được quản lý bằng Flyway tại `JobPortal/BE/src/main/resources/db/migration/` (`spring.flyway.enabled=true`, `spring.flyway.baseline-on-migrate=false`, `spring.jpa.hibernate.ddl-auto=none`):

- **`V1__schema.sql`:** Tạo 8 bảng `companies`, `jobs`, `roles`, `users`, `profiles`, `saved_jobs`, `job_applications` (`UNIQUE (user_id, job_id)`), `contacts`.
- **`V2__seed_companies_jobs_roles.sql`:** Seed 30 công ty, 1.000 job `ACTIVE` và 3 role (`ROLE_JOB_SEEKER`, `ROLE_EMPLOYER`, `ROLE_ADMIN`).
- **`V3__seed_demo_accounts_and_applications.sql`:** Seed 3 tài khoản demo (mật khẩu BCrypt chung `EazyBytes@1803`): `john@gmail.com` (`ROLE_JOB_SEEKER`), `sanjana@gmail.com` (`ROLE_EMPLOYER`, gắn `TechCorp Inc.`), `admin@gmail.com` (`ROLE_ADMIN`); seed 6 đơn ứng tuyển mẫu của `john@gmail.com` (4 đơn `TechCorp Inc.`, 1 đơn `Google`, 1 đơn `Microsoft`) và cập nhật `jobs.applications_count`.
- **`V4__add_job_search_indexes.sql`:** Tạo 4 composite index trên bảng `jobs`:
  - `idx_jobs_status_posted_date (status, posted_date)`
  - `idx_jobs_status_category_experience (status, category, experience_level)`
  - `idx_jobs_status_work_type_remote (status, work_type, remote)`
  - `idx_jobs_status_salary (status, salary_min, salary_max)`
- **`V5__add_status_history_and_outbox.sql`:** Tạo bảng `application_status_history` (index `(application_id, created_at)`, FK `ON DELETE CASCADE` tới `job_applications`), bảng `outbox_events` (`UNIQUE uq_outbox_idempotency_key`, index `(status, next_retry_at)`), và backfill mốc lịch sử trạng thái cho 6 đơn mẫu từ `V3`.

## 7. Transactional Outbox & Gửi Email bất đồng bộ

- **Ghi sự kiện (`OutboxService`):** Dùng `Propagation.MANDATORY` để bắt buộc chạy cùng transaction nghiệp vụ với thao tác nộp/cập nhật đơn. Ghi đồng thời `application_status_history` và `outbox_events` với hai loại sự kiện `APPLICATION_SUBMITTED` (key `APPLICATION_SUBMITTED:{applicationId}`) và `APPLICATION_STATUS_UPDATED` (key `APPLICATION_STATUS_UPDATED:{applicationId}:{historyId}`). `next_retry_at` được cắt về đầu giây để khớp độ chính xác của MySQL `TIMESTAMP`.
- **Relay Worker (`OutboxRelayWorker`):** Chạy theo lịch `@Scheduled` (`outbox.relay.fixed-delay-ms=10000`), bật/tắt qua `outbox.relay.enabled` (mặc định `true` khi chạy ứng dụng, `false` trong cấu hình Surefire khi chạy test Maven):
  - Đọc các sự kiện `PENDING` đã đến hạn `next_retry_at`, giới hạn batch tối đa `10` (`outbox.relay.batch-size`).
  - Claim atomic từng dòng từ `PENDING` sang `PROCESSING`.
  - Gọi `EmailSender.send(...)` bên ngoài DB transaction để không giữ lock/connection khi dịch vụ email phản hồi chậm.
  - Thành công: chuyển `SENT`, xóa `last_error`.
  - Thất bại: tăng `attempts`, lưu thông báo lỗi đã rút gọn tối đa 500 ký tự; nếu chưa đạt `max-attempts` (mặc định `5`) thì chuyển lại `PENDING` với exponential backoff `baseBackoffSeconds * 2^(attempt - 1)` (mặc định `baseBackoffSeconds=30`, số mũ tối đa 10); đạt `max-attempts` chuyển `FAILED`.
  - Giới hạn đã biết: hiện chưa có cơ chế tự thu hồi dòng bị kẹt ở trạng thái `PROCESSING` nếu JVM dừng đột ngột giữa lúc xử lý.
- **Nhà cung cấp email (`OutboxConfig`):**
  - Khi cấu hình đủ `BREVO_API_KEY` và `BREVO_SENDER_EMAIL`: khởi tạo `BrevoEmailSender` gọi Brevo REST API v3 (`https://api.brevo.com/v3/smtp/email`) qua Spring `RestClient` (connect timeout 5s, read timeout 10s), chỉ ghi mã HTTP hoặc tên ngoại lệ khi lỗi để không làm lộ API key.
  - Khi thiếu biến cấu hình: fallback sang `NoOpLogEmailSender` chỉ ghi log.

## 8. Caching, AOP, Auditing & Hiệu năng

- **Caffeine Cache (`CaffeineCacheConfig` + `application.properties`):** Bật `.recordStats()` trên cả 4 vùng cache để cung cấp số liệu hit rate cho `/api/v1/system/status/public`:
  - `jobs`: TTL 10 phút, tối đa 5.000 mục (cấu hình override từ `application.properties`).
  - `companies`: TTL 10 phút, tối đa 500 mục (cấu hình override từ `application.properties`).
  - `public-companies`: TTL 5 phút, tối đa 100 mục (dùng giá trị mặc định trong `CaffeineCacheConfig`).
  - `roles`: TTL 1 ngày, tối đa 100 mục (cấu hình override từ `application.properties`).
  - Tự động xóa cache liên quan khi tạo/cập nhật/xóa công ty (`companies`, `public-companies`) hoặc khi tạo/đổi trạng thái tin tuyển dụng (`public-companies`, `jobs`).
- **AOP (`com.example.BE.aspects`):** `RegisterValidationAspect`, `LoginSuccessAuditAspect`, `LoggingAndPerformanceAspect`, `ExceptionAuditAspect`, `LogAspect`.
- **JPA Auditing:** `AuditorAwareImpl` cập nhật `created_at`, `created_by`, `updated_at`, `updated_by` trên các entity kế thừa `BaseEntity`.
- **Benchmark k6:** Kịch bản tại [jobs-search.k6.js](../benchmarks/jobs-search.k6.js) và kết quả thực đo Trước/Sau trong container 512MB RAM tại [job-search-results.md](./benchmarks/job-search-results.md): payload giảm `98.09%` (`1,047,254 B` -> `20,040 B`), latency p95 giảm `61.91%` (`145.09 ms` -> `55.26 ms`), throughput tăng `3.51x` (`245.67` -> `861.38 RPS`), peak RAM giảm `46.2 MiB` (`345.6` -> `299.4 MiB`), `OOMKilled=false`.

## 9. Frontend Routes & Tích hợp

- **Context providers:** `AuthProvider`, `JobsDataProvider`, `JobProvider`, `CompaniesProvider`, `ThemeProvider`.
- **Phân quyền route:** Thành phần `ProtectedRoute` giới hạn theo `allowedRoles`.
- **Component & Service dùng chung:** `src/components/ApplicationTimeline.jsx` hiển thị thanh giai đoạn (`PENDING`, `IN_REVIEW`, `INTERVIEW`, `HIRED`, bổ sung `REJECTED` nếu bị từ chối) và danh sách mốc lịch sử trạng thái (hỗ trợ loading skeleton, lỗi, rỗng và làm mới) qua 2 hàm `getJobSeekerApplicationTimeline` và `getEmployerApplicationTimeline` trong `src/services/jobApplicationService.js` (endpoint khai báo tại `src/config/api.js`, đều gửi kèm Bearer JWT).
- **HTTP client (`src/config/httpClient.js`):** Dùng timeout `API_TIMEOUT = 65000` ms và theo dõi thời gian chờ từng request để bật `ColdStartBanner` trong `Layout.jsx` khi có request > 3 giây (tự ẩn ngay khi phản hồi xong hoặc bị hủy qua `AbortController`). Tự gắn header `Authorization: Bearer <token>` từ `localStorage` cho endpoint không công khai (không gửi token trên `/auth/login/public`, `/auth/register/public`, `/companies/public`, `/contacts/public`, `/jobs/public`, `/jobs/{id}/public`, `/system/status/public`). Khi nhận HTTP `401` ngoài luồng đăng nhập, tự xóa `authToken` và `jobPortalUser` rồi chuyển về `/login`.
- **Danh sách routes (`src/App.jsx`):**
  - Public: `/`, `/jobs`, `/jobs/:id`, `/companies`, `/companies/:id`, `/login`, `/register`, `/contact`, `/system-status`.
  - `ROLE_JOB_SEEKER`: `/profile`, `/applied-jobs`, `/saved-jobs`.
  - `ROLE_EMPLOYER`: `/post-job`, `/employer/jobs`, `/job-applicants/:jobId`.
  - `ROLE_ADMIN`: `/admin`, `/admin/companies`, `/admin/employers`, `/admin/contact-messages`.

## 10. Đóng gói, Kiểm thử & CI/CD hiện tại

- **Docker:**
  - Backend (`JobPortal/BE/Dockerfile`): multi-stage `eclipse-temurin:17-jdk-alpine` -> `eclipse-temurin:17-jre-alpine`, chạy bằng user non-root `spring`, tham số JVM `-XX:MaxRAMPercentage=65.0 -XX:+ExitOnOutOfMemoryError`, healthcheck `/actuator/health` theo `${PORT:-8082}`.
  - Frontend (`JobPortal/FE/Dockerfile`): multi-stage `node:20-alpine` (`npm ci`, `npm run lint`, `npm run build`, `VITE_API_BASE_URL=/api/v1`) -> `nginx:alpine`, healthcheck `/health`.
  - MySQL (`JobPortal/BE/src/main/resources/sql/Dockerfile.mysql`): từ `mysql:8.4` (dữ liệu và schema khởi tạo qua Flyway của Backend).
  - Compose (`JobPortal/docker-compose.yml`): MySQL cổng host `3308`, Backend cổng `8082` (truyền thêm biến tùy chọn `BREVO_API_KEY`, `BREVO_SENDER_EMAIL`), Frontend cổng `80`.
- **Kubernetes cục bộ (`JobPortal/k8s/`, `kind-config.yaml`):** Namespace `jobportal`, 2 replica Backend (`hunghayho/job-portal-backend:v1.0.1`, rolling update `maxUnavailable: 0`, startup/readiness/liveness probes `/actuator/health`), 2 replica Frontend (`hunghayho/job-portal-frontend:v1.0.1`, probes `/health`), MySQL kèm PVC, ConfigMap và `secret.example.yaml`.
- **Triển khai Vercel & Tài liệu kiến trúc (`JobPortal/FE/vercel.json`, `docs/adr/`, `README.md`):** `vercel.json` cấu hình SPA rewrite `/(.*)` -> `/index.html` để refresh trang con trên Vercel trả `200`; 2 ADR ghi lại quyết định dùng Transactional Outbox (`docs/adr/001-transactional-outbox-over-kafka.md`) và Caffeine + TiDB Cloud Serverless trong giới hạn 512MB (`docs/adr/002-caffeine-and-tidb-within-512mb-free-tier.md`); `README.md` rút gọn phục vụ portfolio kèm benchmark k6 thật và quickstart Docker Compose 3 bước.
- **GitHub Actions:**
  - `.github/workflows/ci.yml`: kích hoạt khi `push` lên mọi nhánh (`branches: ["**"]`), `pull_request` vào `main`, hoặc `workflow_dispatch`; job `check` (MySQL 8.4 service, cài `gitleaks` v8.30.1 kèm kiểm tra SHA-256 và chạy `gitleaks dir . --redact --no-banner` fail-fast trước tiên, sau đó cài Java 17, Node 20, `npm --prefix JobPortal/FE ci`, chạy `npm run check`, luôn upload artifact `jacoco-coverage-report` với `if: always()` (lưu 14 ngày) và upload `backend-surefire-reports` khi thất bại (lưu 7 ngày), không dùng secret nào); job `docker-build` chạy sau `check` trên `main`/PR/`workflow_dispatch`.
  - `.github/workflows/publish-image.yml`: build image cục bộ rồi quét lỗ hổng `CRITICAL` bằng Trivy (`aquasecurity/trivy-action@v0.36.0`, `ignore-unfixed: true`, hiện bật `continue-on-error: true` để báo cáo trước khi nâng cấp Spring Boot/audit base image), sau đó build & push Backend/Frontend lên Docker Hub khi push nhánh `main`, tag `v*.*.*` hoặc chạy thủ công; job Backend gọi `secrets.RENDER_DEPLOY_HOOK_URL` (không in URL, bỏ qua an toàn nếu trống) và smoke test `${RENDER_SERVICE_URL}/actuator/health` (tối đa 24 lần x 10s, bỏ qua nếu chưa cấu hình `vars.RENDER_SERVICE_URL`); job Frontend gọi `secrets.VERCEL_DEPLOY_HOOK_URL` (không in URL, bỏ qua an toàn nếu trống) và smoke test `${VERCEL_APP_URL}/` cùng `/system-status` (HTTP `200`, tối đa 18 lần x 10s, bỏ qua nếu chưa cấu hình `vars.VERCEL_APP_URL`).
- **Quality Harness ở thư mục gốc (`package.json`, `scripts/run-check.mjs`, `.gitleaks.toml`):**
  - `npm run check`: chạy fail-fast theo thứ tự: quét secret (`gitleaks dir . --redact --no-banner`, bỏ qua đường dẫn gitignore như `.env`, `target/`, `node_modules/`, `dist/`, `.git/`), Backend (`spotless:check`, `checkstyle:check` với `CyclomaticComplexity` tối đa `15`, `verify` kèm cổng JaCoCo `LINE` >= `80%`), Frontend (`format:check` bằng Prettier, `eslint . --max-warnings=0` gồm React/Hooks/`jsx-a11y`/`complexity` <= `15`, `vite build`). Ghi chú: `react/prop-types` tắt vì React 19 đã bỏ runtime `propTypes`.
  - `npm run check:quick`: giống `npm run check` nhưng Backend bỏ qua nhóm `@Tag("integration")` (`-Dgroups=!integration`) và không chạy cổng JaCoCo full.
  - `npm run format`: tự động format Backend (`spotless:apply`) và Frontend (`prettier --write`).
- **Hooks:**
  - `lefthook.yml` + `scripts/lefthook-tasks.mjs` (pre-commit, `piped: true`): chạy `gitleaks protect --staged --redact --no-banner`, format & re-stage file staged, lint và compile/build (bỏ qua tests).
  - `.agents/hooks.json`: `Stop` (`.agents/hooks/stop-check-quick.mjs`, chạy `npm run check:quick` và chặn tối đa 1 lần qua `continuationActive`/`executionNum`), `PreToolUse` (`.agents/hooks/block-env-edit.mjs`, chặn ghi/sửa file `.env*` trừ `.env.example`, vẫn cho phép đọc).
- **Project Subagents & MCP (`.agents/agents/`, `.agents/mcp_config.json`):** `reviewer` (read-only branch review theo `docs/REVIEW.md`, `docs/spec.md`, `docs/STANDARDS.md`, frontmatter `model: flash` kèm gợi ý gọi `Gemini Helium (High)`), `ui-check` (kiểm tra UI/brand trên trình duyệt qua Playwright MCP server, lưu ảnh vào `.playwright-mcp/` đã gitignore, không sửa code, frontmatter `model: flash` kèm gợi ý gọi `Gemini Helium (High)`), và cấu hình Playwright MCP tại `.agents/mcp_config.json`.
- **Bộ test Backend hiện có (`JobPortal/BE/src/test/java/com/example/BE/` — 16 lớp, 5 lớp integration gắn `@Tag("integration")`):**
  - Integration (`@Tag("integration")`): `BeApplicationTests`, `controller/JobSearchApiTest`, `controller/ApplicationTimelineApiTest`, `outbox/OutboxRelayWorkerTest`, `service/JobConcurrencyAndCacheTest`
  - Unit / MockMvc / Security: `security/SecurityAuthorizationTest`, `security/RateLimitFilterTest`, `system/SystemStatusControllerTest`, `logging/CorrelationIdFilterTest`, `exception/GlobalExceptionHandlerTest`, `controller/UserControllerTest`, `service/JobServiceAuthorizationTest`, `service/UserServiceImplTest`, `service/ContactServiceImplTest`, `unit/MapperAndAuthUnitTest`, `unit/CompanyAndAspectsUnitTest`
  - Helper test: `security/TestJwtHelper` (tạo signing key động cho test, không hardcode secret)
