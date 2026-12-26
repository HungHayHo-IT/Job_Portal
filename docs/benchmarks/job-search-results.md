# Benchmark k6 Trước/Sau: API Tìm kiếm & Phân trang Việc làm

## 1. Bối cảnh và endpoint so sánh

Tài liệu này ghi lại số liệu đo thực tế giữa luồng cũ (FE tải toàn bộ công ty kèm toàn bộ job rồi tự lọc trên trình duyệt) và luồng mới (phân trang/lọc/sắp xếp phía server dùng JPA Specification + composite index Flyway V4 + `@EntityGraph`).

- **Trước (`MODE=old`):** `GET /api/v1/companies/public` — trả toàn bộ 30 công ty và 1.000 job `ACTIVE` trong 1 response JSON.
- **Sau (`MODE=new`):** `GET /api/v1/jobs/public?page=0&size=20&category=Technology&sort=recent` — trả đúng 20 job đầu tiên thuộc ngành `Technology` (tổng 114 job khớp trên 1.000 job `ACTIVE`) kèm metadata phân trang.
- **Dữ liệu seed (`jobportaldb`, Flyway V1–V4):** 30 công ty, 1.000 job `ACTIVE` (trong đó 114 job `Technology`), 3 role, 3 tài khoản demo, 6 đơn ứng tuyển.

## 2. Môi trường đo và cấu hình tải

- **Ngày đo:** 2026-12-26
- **Máy host:** Intel Core i5-10210U @ 1.60GHz (4 cores / 8 logical processors), RAM 15.8 GiB, Windows + Docker Desktop
- **Container BE đo tải:** `jobportal-backend:latest` (chạy mới hoàn toàn cho mỗi chế độ `old` và `new`), mạng `jobportal_default`, giới hạn cứng `--memory=512m --memory-swap=512m`, JVM mặc định `-XX:MaxRAMPercentage=75.0`, `spring.jpa.show-sql=true`, `LOG_LEVEL=INFO`
- **Container DB:** `jobportal-mysql` (`jobportal-mysql:8.4`)
- **Công cụ load test:** `grafana/k6:latest` (`k6 v2.4.0`, `go1.27.3`, `linux/amd64`), script [jobs-search.k6.js](../../benchmarks/jobs-search.k6.js)
- **Cấu hình tải:** `VUS=20`, `DURATION=30s`, không `sleep()` trong vòng lặp (đo throughput tối đa và tail latency dưới 20 kết nối đồng thời). Mỗi chế độ chạy trên một container riêng để cache Caffeine và heap JVM sạch hoàn toàn trước khi đo.

> **Lưu ý về cache Caffeine:** Cả hai endpoint đều gắn `@Cacheable` (`public-companies` và `jobs`). Vì vậy, vòng chạy tải k6 lặp lại 1 URL đo chủ yếu chi phí **serialization, GC, CPU và băng thông mạng** (0 câu SQL khi cache hit). Hiệu quả truy vấn DB khi cache miss được đo riêng bằng `curl` lạnh (request đầu tiên sau khi container khởi động) kết hợp `MySQL EXPLAIN ANALYZE` ở mục 4.

## 3. Bảng so sánh tổng hợp Trước vs Sau

| Chỉ số | Trước (`MODE=old`) | Sau (`MODE=new`) | Thay đổi |
| --- | ---: | ---: | ---: |
| Payload size / response | 1,047,254 B (1,022.71 KiB) | 20,040 B (19.57 KiB) | **-98.09%** (nhỏ hơn 52.26x) |
| Latency avg | 80.54 ms | 22.69 ms | **-71.83%** (3.55x nhanh hơn) |
| Latency min | 16.02 ms | 2.13 ms | -86.70% |
| Latency p50 (med) | 75.08 ms | 18.65 ms | **-75.16%** (4.03x nhanh hơn) |
| Latency p90 | 125.58 ms | 44.65 ms | -64.44% |
| Latency p95 | 145.09 ms | 55.26 ms | **-61.91%** (2.63x nhanh hơn) |
| Latency p99 | 186.12 ms | 80.62 ms | -56.68% |
| Latency max | 305.72 ms | 191.17 ms | -37.47% |
| Throughput (`http_reqs`) | 245.67 RPS | 861.38 RPS | **+250.63%** (tăng 3.51x) |
| Tổng request hoàn tất (30s) | 7,393 | 25,873 | **3.50x** |
| Network nhận về (`data_received`) | 7.8 GB (258 MB/s) | 529 MB (18 MB/s) | **-93.2%** tổng dung lượng (tốc độ giảm 14.33x) |
| Network gửi đi (`data_sent`) | 791 kB (26 kB/s) | 3.9 MB (128 kB/s) | Tăng theo số request (3.50x) |
| Error rate (`http_req_failed`) | 0.00% (0 / 7,393) | 0.00% (0 / 25,873) | Đạt ngưỡng `< 1%` |
| Checks passed | 100.00% (22,176 / 22,176) | 100.00% (77,616 / 77,616) | Đạt ngưỡng `> 99%` |
| RAM container Idle (sau health UP) | 312.2 MiB / 512 MiB (60.97%) | 279.7 MiB / 512 MiB (54.63%) | -32.5 MiB |
| RAM container Peak khi chịu tải | 345.6 MiB / 512 MiB (67.50%) | 299.4 MiB / 512 MiB (58.48%) | **-46.2 MiB** (-13.37%) |
| RAM container sau tải | 337.8 MiB / 512 MiB (65.98%) | 279.0 MiB / 512 MiB (54.49%) | -58.8 MiB |
| CPU Peak (`docker stats`) | 603.77% | 645.99% | Cùng chạm trần đa nhân host khi không `sleep()` |
| Trạng thái `OOMKilled` | `false` (`ExitCode=0`) | `false` (`ExitCode=0`) | Ổn định trong 512 MiB |
| SQL query count (cold cache miss) | 1 câu SQL (join + distinct 1,000 rows) | 2 câu SQL (1 data `LIMIT 20` + 1 count) | Không bị N+1 |
| SQL query count (warm / trong k6) | 0 câu SQL | 0 câu SQL | Trúng cache Caffeine |

*Lưu ý cách lấy mẫu `docker stats`:* 10 mẫu mỗi lượt chạy (chu kỳ lấy mẫu ~2 giây trong lúc k6 chạy 30 giây). Độ trễ cold/warm đo bằng `curl.exe` từ host qua cổng map `18082`:
- `MODE=old`: cold `0.506509 s`, warm `0.064059 s`.
- `MODE=new`: cold `0.308836 s` (**-39.03%**), warm `0.027451 s` (**-57.15%**).

## 4. Phân tích truy vấn DB (`Hibernate` SQL + MySQL `EXPLAIN ANALYZE`)

### Endpoint cũ (`MODE=old` — 1 câu SQL)
Hibernate sinh 1 câu `SELECT DISTINCT c1_0..., j1_0... FROM companies c1_0 JOIN jobs j1_0 ON c1_0.id=j1_0.company_id WHERE j1_0.status=?`.

Kết quả `EXPLAIN ANALYZE` (`status = 'ACTIVE'`):
- `cost=437..452`, `actual time=33.4..33.9 ms`, `rows=1000`.
- Phải quét toàn bảng `companies` (30 dòng), index lookup `jobs.company_id` rồi lọc `status = 'ACTIVE'` (trả 1.000 dòng), sau đó **tạo temporary table để deduplication (`DISTINCT`)**.

```text
-> Table scan on <temporary>  (cost=437..452 rows=964) (actual time=33.4..33.9 rows=1000 loops=1)
    -> Temporary table with deduplication  (cost=437..437 rows=964) (actual time=33.4..33.4 rows=1000 loops=1)
        -> Nested loop inner join  (cost=341 rows=964) (actual time=0.685..6.15 rows=1000 loops=1)
            -> Table scan on c1_0  (cost=3.25 rows=30) (actual time=0.544..0.694 rows=30 loops=1)
            -> Filter: (j1_0.`status` = 'ACTIVE')  (cost=8.14 rows=32.1) (actual time=0.0116..0.173 rows=33.3 loops=30)
                -> Index lookup on j1_0 using company_id (company_id=c1_0.id)  (cost=8.14 rows=32.1) (actual time=0.011..0.159 rows=33.3 loops=30)
```

### Endpoint mới (`MODE=new` — 2 câu SQL)
Hibernate sinh 2 câu SQL (không phát sinh N+1 nhờ `@EntityGraph(attributePaths = "company")`):
1. **Data query:** `SELECT ... FROM jobs j1_0 JOIN companies c1_0 ON c1_0.id=j1_0.company_id WHERE j1_0.status=? AND j1_0.category=? ORDER BY j1_0.posted_date DESC, j1_0.id DESC LIMIT ?,?`
2. **Count query:** `SELECT COUNT(j1_0.id) FROM jobs j1_0 WHERE j1_0.status=? AND j1_0.category=?`

Kết quả `EXPLAIN ANALYZE` (`status = 'ACTIVE'`, `category = 'Technology'`, `LIMIT 0, 20`):
- **Data query:** `cost=74.8`, `actual time=0.877..0.911 ms`, `rows=20`. Dùng composite index `idx_jobs_status_category_experience` quét 114 dòng thay vì 1.000 dòng, sắp xếp và lấy đúng 20 dòng rồi tra `companies` theo `PRIMARY` key 20 lần. Không tạo temporary table.
- **Count query:** `cost=30.6`, `actual time=0.0566 ms`, `rows=1`. Dùng **covering index lookup** trên `idx_jobs_status_category_experience` (114 dòng), không chạm data page bảng `jobs`.
- **Tổng thời gian DB thực thi (cache miss):** `0.911 + 0.0566 = 0.968 ms` so với `33.9 ms` ở endpoint cũ (**nhanh hơn 35.0x**; riêng data query nhanh hơn 37.2x).

```text
-- Data query
-> Limit: 20 row(s)  (cost=74.8 rows=20) (actual time=0.877..0.911 rows=20 loops=1)
    -> Nested loop inner join  (cost=74.8 rows=114) (actual time=0.876..0.909 rows=20 loops=1)
        -> Sort: j1_0.posted_date DESC, j1_0.id DESC  (cost=34.9 rows=114) (actual time=0.86..0.871 rows=20 loops=1)
            -> Index lookup on j1_0 using idx_jobs_status_category_experience (status='ACTIVE', category='Technology')  (cost=34.9 rows=114) (actual time=0.0414..0.332 rows=114 loops=1)
        -> Single-row index lookup on c1_0 using PRIMARY (id=j1_0.company_id)  (cost=0.251 rows=1) (actual time=0.00169..0.00171 rows=1 loops=20)

-- Count query
-> Aggregate: count(j1_0.id)  (cost=30.6 rows=1) (actual time=0.0566..0.0566 rows=1 loops=1)
    -> Covering index lookup on j1_0 using idx_jobs_status_category_experience (status='ACTIVE', category='Technology')  (cost=19.2 rows=114) (actual time=0.0125..0.053 rows=114 loops=1)
```

## 5. Đánh giá độ ổn định trên giới hạn 512MB RAM

- Cả hai chế độ đều hoàn tất 30s tải liên tục (20 VUs, không `sleep()`) với `OOMKilled=false` và `0%` lỗi.
- Với cấu hình JVM mặc định hiện tại (`-XX:MaxRAMPercentage=75.0`), endpoint mới giữ peak RAM ở **299.4 MiB / 512 MiB (58.48%)** — còn trống hơn 212 MiB headroom, thấp hơn **46.2 MiB** so với endpoint cũ (345.6 MiB, 67.50%).
- Khi chuyển sang production trên Render Free 512MB RAM ở Task 15, việc hạ `-XX:MaxRAMPercentage=65.0`, tắt `spring.jpa.show-sql=false`, giảm `HikariCP maximum-pool-size=5` và tắt export OTLP mặc định sẽ giảm thêm mức tiêu thụ RAM nền và tránh I/O log thừa.

## 6. Cách chạy lại benchmark

Khởi chạy container BE giới hạn 512 MiB (cùng network với `jobportal-mysql`):

```powershell
docker run -d --name jobportal-backend-bench `
  --network jobportal_default `
  --memory=512m --memory-swap=512m `
  -p 18082:8082 `
  --env-file "JobPortal/.env" `
  -e "DB_URL=jdbc:mysql://mysql:3306/jobportaldb?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC" `
  -e "APP_CORS_ALLOWED_ORIGINS=http://localhost,http://localhost:5173" `
  -e "LOG_LEVEL=INFO" `
  jobportal-backend:latest
```

Chạy k6 bằng Docker (hoặc thay `docker run ... grafana/k6:latest run /scripts/jobs-search.k6.js` bằng `k6 run` nếu máy có sẵn k6 CLI):

```powershell
# Endpoint cũ
docker run --rm --network jobportal_default `
  -v "${PWD}\benchmarks:/scripts:ro" `
  -e MODE=old -e BASE_URL=http://jobportal-backend-bench:8082 -e VUS=20 -e DURATION=30s `
  grafana/k6:latest run /scripts/jobs-search.k6.js

# Endpoint mới (nên tạo lại container bench sạch trước khi chạy MODE=new)
docker run --rm --network jobportal_default `
  -v "${PWD}\benchmarks:/scripts:ro" `
  -e MODE=new -e BASE_URL=http://jobportal-backend-bench:8082 -e VUS=20 -e DURATION=30s `
  grafana/k6:latest run /scripts/jobs-search.k6.js

# Dọn container tạm
docker rm -f jobportal-backend-bench
```
