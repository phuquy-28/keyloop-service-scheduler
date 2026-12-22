# Unified Service Scheduler (Keyloop Scenario A)

Backend service for querying availability, booking, reading and cancelling dealership service appointments.

**Tech stack:** Java 21 · Spring Boot 3.4 · PostgreSQL 16 + Flyway · Spring Data JPA · springdoc-openapi · Actuator + Micrometer · Docker Compose · Testcontainers (PostgreSQL 16, no H2).

---

## Prerequisites

- **Docker** + **Docker Compose** (to run the stack)
- **Java 21** + **Maven** (only to run tests; the repo includes the `./mvnw` wrapper)
- A running Docker daemon for tests (Testcontainers spins up PostgreSQL 16)

## Quick start (one command)

```bash
docker compose up --build
```

This starts PostgreSQL 16 and the API. Wait until `scheduler-app` reports `healthy`.

| Endpoint | URL |
|---|---|
| API base | `http://localhost:8080` |
| Swagger UI | `http://localhost:8080/swagger-ui.html` |
| OpenAPI JSON | `http://localhost:8080/v3/api-docs` |
| Health | `http://localhost:8080/actuator/health` |
| Prometheus metrics | `http://localhost:8080/actuator/prometheus` |

Stop with `docker compose down` (add `-v` to also drop the database volume for a fresh seed).

## Run tests (one command)

```bash
./mvnw test
```

> Tests require Docker to be running: all repository/integration tests use **Testcontainers with PostgreSQL 16** (never H2). Unit tests are pure in-process.

The suite covers:
- **Unit** — business-hours boundaries/DST, deterministic allocation, SQLState mapping, EV/skill mismatch → error codes.
- **Integration** — full API lifecycle (availability → book → get → cancel → slot freed again), adjacent half-open slots, EV bay/technician matching, 400/404/409 ProblemDetail responses.
- **Concurrency** — 15 threads competing for the last EV slot → exactly 1 × `201`, 14 × `409`, 1 row in DB.
- **Idempotency** — 5 threads with the same `Idempotency-Key` → identical appointment id, 1 row persisted.

---

## Seed data (deterministic ids)

Migration `V2__seed_data.sql` seeds:

| Entity | Ids |
|---|---|
| Dealership | `1` — Keyloop Motors London (`Europe/London`, 08:00–18:00) |
| Services | `1` Oil Change (30m), `2` Brake Inspection (60m), `3` EV Battery Check (45m, requires EV bay) |
| Bays | `1` Standard, `2` EV (`supports_ev = true`) |
| Technicians | `1` Alice Nguyen (Oil Change, Brake Inspection), `2` Bob Patel (Oil Change, EV Battery Check) |
| Vehicles | `1` Toyota Corolla (John Smith), `2` Tesla Model 3 (Jane Doe) |

### Deterministic UUIDs for demo requests

Use these fixed UUIDs as `Idempotency-Key` / `X-Correlation-Id` values so repeated demo runs are reproducible:

| Purpose | UUID |
|---|---|
| Booking 1 — idempotency key | `11111111-1111-4111-8111-111111111111` |
| Booking 2 — idempotency key | `22222222-2222-4222-8222-222222222222` |
| Booking 3 — idempotency key | `33333333-3333-4333-8333-333333333333` |
| Correlation id | `44444444-4444-4444-8444-444444444444` |

---

## cURL examples

```bash
# 1. Availability for an Oil Change at dealership 1 on 2026-12-22 (UTC window)
curl "http://localhost:8080/api/v1/availability?dealershipId=1&serviceId=1&from=2026-12-22T08:00:00Z&to=2026-12-22T12:00:00Z"

# 2. Book an appointment (Idempotency-Key makes this safe to retry)
curl -i -X POST "http://localhost:8080/api/v1/appointments" \
  -H "Content-Type: application/json" \
  -H "Idempotency-Key: 11111111-1111-4111-8111-111111111111" \
  -H "X-Correlation-Id: 44444444-4444-4444-8444-444444444444" \
  -d '{"dealershipId":1,"serviceId":1,"startTime":"2026-12-22T09:00:00Z","vehicleId":1}'

# 3. Replay the same Idempotency-Key -> 200 with the original appointment (no duplicate)
curl -i -X POST "http://localhost:8080/api/v1/appointments" \
  -H "Content-Type: application/json" \
  -H "Idempotency-Key: 11111111-1111-4111-8111-111111111111" \
  -d '{"dealershipId":1,"serviceId":1,"startTime":"2026-12-22T09:00:00Z","vehicleId":1}'

# 4. Read an appointment (scoped by dealership)
curl "http://localhost:8080/api/v1/appointments/1?dealershipId=1"

# 5. Conflict: EV Battery Check needs the single EV bay (bay 2) + Bob; second booking at
#    the same slot returns 409 NO_AVAILABLE_BAY
curl -i -X POST "http://localhost:8080/api/v1/appointments" \
  -H "Content-Type: application/json" \
  -H "Idempotency-Key: 33333333-3333-4333-8333-333333333333" \
  -d '{"dealershipId":1,"serviceId":3,"startTime":"2026-12-22T10:00:00Z","vehicleId":2}'

curl -i -X POST "http://localhost:8080/api/v1/appointments" \
  -H "Content-Type: application/json" \
  -H "Idempotency-Key: 22222222-2222-4222-8222-222222222222" \
  -d '{"dealershipId":1,"serviceId":3,"startTime":"2026-12-22T10:00:00Z","vehicleId":2}'

# 6. Cancel (frees bay + technician immediately; idempotent)
curl -i -X PATCH "http://localhost:8080/api/v1/appointments/1/cancel?dealershipId=1"
```

For the complete walkthrough (including `NO_QUALIFIED_TECHNICIAN`, `OUTSIDE_BUSINESS_HOURS`, validation errors) run `docs/demo-requests.sh` or use `docs/requests.http`.

### Error responses (RFC 7807 `application/problem+json`)

Errors include an extension `"code"`:

| `code` | HTTP | Meaning |
|---|---|---|
| `NO_AVAILABLE_BAY` | 409 | No bay (e.g. EV bay) free for the slot |
| `NO_QUALIFIED_TECHNICIAN` | 409 | No qualified technician free for the slot |
| `CONCURRENT_BOOKING_CONFLICT` | 409 | DB exclusion constraint (`23P01`) backstop tripped |
| `OUTSIDE_BUSINESS_HOURS` | 400 | Slot outside dealership-local operating hours |
| `INVALID_SLOT` | 400 | Invalid slot (e.g. end before start) |
| `VALIDATION_FAILED` | 400 | Bean Validation / malformed request |
| `RESOURCE_NOT_FOUND` | 404 | Unknown or out-of-dealership-scope resource |

### Observability

- `X-Correlation-Id` is accepted (or generated) per request, echoed in the response, and placed in SLF4J MDC (included in ECS JSON logs as `correlationId`).
- Micrometer metrics exposed at `/actuator/prometheus`: `scheduler_booking_attempts_total{outcome=...}` and `scheduler_booking_duration_seconds`; health at `/actuator/health`.

---

## AI Collaboration Narrative

I built this service using **OpenCode** with **DeepSeek V4.1** as my primary coding agent, following a lightweight spec-driven workflow rather than ad-hoc prompting.

### 1. Strategy for Directing the AI
Before generating any application code, I authored two persistent guardrail documents and kept them in the agent's context across every session:
- **`AGENTS.md`**: Hard engineering invariants — UTC `TIMESTAMPTZ` storage, half-open `[start, end)` intervals, 2-layer double-booking defense (pessimistic locking in strict `service_bays` → `technicians` `id ASC` order + PostgreSQL `btree_gist` partial exclusion constraints), `Idempotency-Key` replay semantics, and PostgreSQL 16 Testcontainers only (no H2).
- **`SYSTEM_DESIGN.md`**: The single source of truth for assumptions, ERD, REST contracts, RFC 7807 error codes, and architectural trade-offs.

Instead of asking the agent to generate the entire service in one shot, I broke implementation into five verified vertical slices: **System Design → Project Scaffold & Flyway Migrations → Domain/Locking/Service Layer → REST, Error Handling & Observability → Test Suite**. I did not move to the next slice until the current diff compiled, passed review, and matched the spec.

### 2. Verification, Debugging & Bugs Caught from the AI
While the agent accelerated boilerplate and Spring/JPA scaffolding, treating its output as untrusted until verified caught three real defects:

1. **Silent timezone corruption from `hibernate.jdbc.time_zone: UTC`**: During scaffolding, the agent added this property to `application.yml`. Because dealership operating hours are stored in wall-clock `TIME` columns (`open_time` / `close_time`), Hibernate shifted `LocalTime` values when running on a non-UTC host JVM (e.g., `08:00–18:00` was read back as `16:00–02:00`), causing valid 09:00 bookings to fail with `400 OUTSIDE_BUSINESS_HOURS`. Since appointment timestamps already use `Instant` / `TIMESTAMPTZ`, I removed the property. Crucially, the Docker container runs in UTC and would have masked this bug locally—running Testcontainers integration tests on the host JVM is what surfaced it.
2. **Broken Maven wrapper distribution URL**: When generating the wrapper (`mvn -N wrapper:wrapper -Dmaven=3.9.14`), the version argument was mishandled and `.mvn/wrapper/maven-wrapper.properties` pointed to a non-existent URL (`.../apache-maven/3/apache-maven-3-bin.zip`). I manually corrected it to `3.9.14` and verified `./mvnw test` cleanly.
3. **Off-by-one seed sequence**: On manual SQL review of `V2__seed_data.sql`, I caught a `setval(pg_get_serial_sequence('appointments','id'), 1)` call—which defaults to `is_called = true` and would have caused the first booked appointment to receive ID `2` instead of `1`. I removed it so deterministic demo flows match the documented contract.

### 3. Ensuring Final Code Quality
To take full ownership of the final codebase, I enforced three quality gates before submission:
- **Manual critical-path audit**: I reviewed all Flyway SQL constraints, repository `FOR UPDATE` queries, transaction boundaries, and `SQLState` (`23P01` / `23505`) exception mappings line by line to ensure no lock-ordering inversions or swallowed rollback exceptions existed.
- **Empirical concurrency proof**: Rather than relying on code inspection alone, I validated the core guarantees under real PostgreSQL 16 via Testcontainers—including a 15-thread contention test (strictly 1 × `201`, 14 × `409`, 1 DB row) and a 5-thread concurrent idempotency test.
- **Clean-slate end-to-end verification**: Verified `docker compose down -v && docker compose up --build`, executed the full `docs/demo-requests.sh` walkthrough, and inspected ECS JSON logs (`correlationId`) and `/actuator/prometheus` metrics directly.
