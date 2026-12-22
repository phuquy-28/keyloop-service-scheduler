# Project: Unified Service Scheduler (Keyloop Technical Challenge - Scenario A)

## Tech Stack
- Language: Java 21
- Framework: Spring Boot 3.4+ (Maven with wrapper `./mvnw`)
- Database: PostgreSQL 16 + Flyway migrations
- API Docs: springdoc-openapi (Swagger UI)
- Observability: Spring Boot Actuator, Micrometer (Prometheus), structured JSON logging with `correlationId` in MDC
- Containerization: Docker + Docker Compose (one-command local run)

## Core Architecture & Non-Negotiable Rules
1. **Time Handling:** Store all timestamps in UTC (`TIMESTAMPTZ`). Validate appointments against each dealership's local timezone and operating hours (`open_time` to `close_time`).
2. **Half-Open Intervals:** Use `[start_time, end_time)` semantics. Adjacent appointments (e.g., 09:00-10:00 and 10:00-11:00) MUST NOT overlap (`existing.start_time < new_end AND existing.end_time > new_start`).
3. **2-Layer Double-Booking Prevention:**
   - **Layer 1 (Application):** Inside `@Transactional`, acquire pessimistic row locks (`SELECT ... FOR UPDATE`) in strict global order: lock candidate `service_bays` (`ORDER BY id ASC`) FIRST, then qualified `technicians` (`ORDER BY id ASC`) SECOND to prevent deadlocks. Do NOT use `SKIP LOCKED`.
   - **Layer 2 (Database):** Enable `btree_gist` extension and add partial PostgreSQL Exclusion Constraints (`EXCLUDE USING gist`) on `appointments` for both `service_bay_id` and `technician_id` with `tstzrange(start_time, end_time, '[)') WITH &&` `WHERE (status = 'CONFIRMED')`.
   - Map PostgreSQL `SQLState 23P01` (`exclusion_violation`) cleanly to HTTP `409 Conflict` via `@RestControllerAdvice` using RFC 7807 `ProblemDetail`.
4. **Idempotency:** Support `Idempotency-Key` header on `POST /api/v1/appointments` with a `UNIQUE` constraint on `appointments.idempotency_key`. Replaying the same key returns the existing appointment without creating duplicates (handle concurrent duplicate keys catching `SQLState 23505`).
5. **Deterministic Allocation:** Select available bay and technician deterministically (e.g., least busy qualified technician on that day, tie-break by `id ASC`).
6. **Testing Rules:**
   - NEVER use H2 in-memory database. All repository/integration tests MUST use **Testcontainers with PostgreSQL 16**.
   - MUST include a multi-threaded concurrency test (15+ threads booking the exact same last slot -> strictly 1 succeeds `201`, rest get `409`) and a concurrent idempotency test.

## Verification Commands
- Build & run all tests: `./mvnw test`
- Run locally: `docker compose up --build`