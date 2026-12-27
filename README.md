# Job Portal

Full-stack recruitment platform built with Spring Boot 3.2.4 (Java 17), React 19, MySQL 8.4 / TiDB Cloud, Flyway (`V1`–`V5`), Transactional Outbox, Bucket4j, and Docker/CI/CD tuned for a 512MB RAM free-tier container.

[![Job Portal CI](https://github.com/HungHayHo-IT/Job_Portal/actions/workflows/ci.yml/badge.svg)](https://github.com/HungHayHo-IT/Job_Portal/actions/workflows/ci.yml)
[![Publish Docker Images](https://github.com/HungHayHo-IT/Job_Portal/actions/workflows/publish-image.yml/badge.svg)](https://github.com/HungHayHo-IT/Job_Portal/actions/workflows/publish-image.yml)

## Live Demo & Demo Accounts

- **Web App (Vercel):** https://job-portal-fe-sooty.vercel.app
- **System Status:** https://job-portal-fe-sooty.vercel.app/system-status
- **Backend Health:** https://jobportal-backend-19ob.onrender.com/actuator/health

Hosted on Render Free (`512MB RAM`); after 15 minutes of inactivity the first request wakes the server (~30–60s) and the UI automatically shows a waiting banner (`65s` Axios timeout).

All 3 seeded accounts share password `EazyBytes@1803` and can be used via the **Quick 1-Click Demo Login** buttons on `/login`:

| Role | Email | Default Route | Scope |
| --- | --- | --- | --- |
| Job Seeker | `john@gmail.com` | `/applied-jobs` | Search/save/apply jobs, profile/CV upload, application timeline |
| Employer (`TechCorp Inc.`) | `sanjana@gmail.com` | `/employer/jobs` | Post jobs, manage applicants, update status + timeline |
| Admin | `admin@gmail.com` | `/admin` | Manage companies, promote employers, handle contact messages |

## Architecture (Outbox & Zero-Cost Deploy)

```mermaid
flowchart LR
    U["Browser / Recruiter"] --> FE["Vercel Free (React 19 SPA)"]
    FE -->|"HTTPS + Bearer JWT"| BE["Render Free 512MB (Spring Boot 3.2.4)"]
    BE --> C["In-Process Caffeine Cache + Bucket4j"]
    BE --> DB["TiDB Cloud Serverless / MySQL 8.4 (Flyway V1-V5)"]
    BE -->|"Same @Transactional"| OB["outbox_events + application_status_history"]
    RW["OutboxRelayWorker (10s poll, batch <= 10)"] -->|"Read/Claim"| OB
    RW -->|"HTTP outside TX"| BR["Brevo REST API v3 (Async Email)"]
    GHA["GitHub Actions (CI + Trivy + Docker Hub)"] -->|"Deploy Hook"| BE
```

### Engineering Highlights

- **Server-side search & pagination:** `GET /api/v1/jobs/public` uses JPA Specification, `@EntityGraph(attributePaths = "company")`, and composite indexes from Flyway `V4`, synced to URL query params on `/jobs`.
- **Security & BOLA/IDOR protection:** Stateless JWT (`JJWT 0.12.5`), strict route ordering in `PathConfig` / `JobPortalSecurityConfig`, service-layer ownership checks (`company_id`, `user_id`), and RFC 7807 `ProblemDetail` errors.
- **Transactional Outbox & Timeline:** `OutboxService` (`Propagation.MANDATORY`) writes history and outbox events atomically with application changes; `OutboxRelayWorker` calls Brevo outside the DB transaction with exponential backoff and idempotency keys.
- **Protection & observability:** Bucket4j rate limiting (`10` rpm auth, `5` rpm apply/status update), Caffeine `.recordStats()` surfaced on `/system-status`, `CorrelationIdFilter` returning `X-Request-Id` on every response (including `401`/`403`/`429`), and 1-line JSON logs in `prod`.
- **Atomic concurrency control:** `applications_count` uses atomic SQL updates before inserting/deleting applications to preserve InnoDB lock ordering and reject `CLOSED` or expired postings.
- **CI/CD quality harness:** `gitleaks` secret scan, Spotless, Checkstyle (complexity <= 15), JUnit 5 + integration tests on MySQL 8.4, JaCoCo `LINE >= 80%`, Prettier, ESLint (`jsx-a11y`, `--max-warnings=0`), Vite build, and Trivy image scan.

## Performance Benchmark (k6, 512MB RAM Container)

Measured on `grafana/k6` (`20 VUs`, `30s`, no sleep) comparing the legacy unpaginated endpoint (`GET /api/v1/companies/public`) against the paginated endpoint (`GET /api/v1/jobs/public?page=0&size=20&category=Technology&sort=recent`). Full methodology and `EXPLAIN ANALYZE` plans are in [job-search-results.md](docs/benchmarks/job-search-results.md) (script: [jobs-search.k6.js](benchmarks/jobs-search.k6.js)).

| Metric | Before (`companies/public`) | After (`jobs/public`) | Change |
| --- | ---: | ---: | ---: |
| Payload size / response | `1,022.71 KiB` | `19.57 KiB` | **-98.09%** |
| Latency p50 | `75.08 ms` | `18.65 ms` | **-75.16%** |
| Latency p95 | `145.09 ms` | `55.26 ms` | **-61.91%** |
| Throughput | `245.67 RPS` | `861.38 RPS` | **+250.63% (3.51x)** |
| Cold DB query (`EXPLAIN ANALYZE`) | `33.9 ms` | `0.968 ms` | **35.0x faster** |
| Peak container RAM (`512MB` limit) | `345.6 MiB` | `299.4 MiB` | **-46.2 MiB (`OOMKilled=false`)** |
| Error rate (`http_req_failed`) | `0.00%` | `0.00%` | `< 1%` target |

## Architecture Decision Records & Docs

- [ADR-001: Transactional Outbox over Kafka/RabbitMQ](docs/adr/001-transactional-outbox-over-kafka.md)
- [ADR-002: Caffeine In-Memory & TiDB Cloud within 512MB Free Tier](docs/adr/002-caffeine-and-tidb-within-512mb-free-tier.md)
- [Product Specification (current state)](docs/spec.md)
- [Coding Standards](docs/STANDARDS.md) | [Review Checklist](docs/REVIEW.md)

## Quickstart (Docker Compose — 3 Steps)

1. **Configure environment:** copy `JobPortal/.env.example` to `JobPortal/.env` and set `MYSQL_ROOT_PASSWORD`, `DB_USERNAME`, `DB_PASSWORD`, and `JWT_SECRET` (at least 32 characters). Optionally add `BREVO_API_KEY` and `BREVO_SENDER_EMAIL` to send real emails (falls back to `NoOpLogEmailSender` when omitted).
2. **Build and start the stack:**
   ```bash
   cd JobPortal
   docker compose up -d --build
   ```
   Flyway (`V1`–`V5`) automatically initializes the schema and seeds 30 companies, 1,000 active jobs, 3 demo accounts, and 6 sample applications.
3. **Open the app:**
   - Web UI: `http://localhost`
   - System Status: `http://localhost/system-status`
   - Swagger UI: `http://localhost:8082/swagger-ui.html`

## Zero-Cost Cloud Deploy Checklist

| Service | Configuration |
| --- | --- |
| **Vercel Free (FE)** | Root Directory: `JobPortal/FE`; SPA rewrite in [vercel.json](JobPortal/FE/vercel.json); env `VITE_API_BASE_URL=https://<render-url>/api/v1` |
| **Render Free (BE, 512MB)** | Docker image from `JobPortal/BE/Dockerfile`; env `SPRING_PROFILES_ACTIVE=prod`, `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `JWT_SECRET`, `APP_CORS_ALLOWED_ORIGINS=https://<vercel-url>`, `BREVO_API_KEY`, `BREVO_SENDER_EMAIL` |
| **TiDB Cloud Serverless** | Free cluster (MySQL 8 compatible); use TLS JDBC `DB_URL` (`sslMode`); verify Flyway `V1`–`V5` migration before opening traffic |
| **Brevo Free** | Generate REST API key and verify sender email (`300` emails/day quota protected by Bucket4j) |
| **GitHub Actions** | Set `vars.DOCKERHUB_USERNAME`, `secrets.DOCKERHUB_TOKEN`, `secrets.RENDER_DEPLOY_HOOK_URL`, `vars.RENDER_SERVICE_URL`, `secrets.VERCEL_DEPLOY_HOOK_URL`, and `vars.VERCEL_APP_URL` for `publish-image.yml` auto-deploy + BE/FE smoke tests |

## Local Quality Checks

```bash
npm run check        # gitleaks, Spotless, Checkstyle, unit + integration tests, JaCoCo >= 80%, Prettier, ESLint, Vite build
npm run check:quick  # Fast gate (skips @Tag("integration") and full JaCoCo check)
npm run format       # Auto-format Backend (Spotless) and Frontend (Prettier)
```
