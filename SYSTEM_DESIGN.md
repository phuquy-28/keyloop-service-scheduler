# SYSTEM_DESIGN — Unified Service Scheduler (Scenario A: Backend)

> Status: design baseline, derived from the non-negotiable rules in `AGENTS.md`. No Java code is implied by this document; it is the reference for the implementation that follows.

---

## 1. Problem Scope & Explicit Assumptions

### Scope
A single backend service exposes a REST API that lets a client (upstream system / dealer portal) query service availability, book a service appointment, read an appointment, and cancel it. The service must guarantee, under concurrency, that no bay and no technician is ever double-booked for an overlapping `CONFIRMED` appointment.

### Explicit Assumptions

| Topic | Assumption |
|---|---|
| **Time handling (UTC storage)** | All appointment timestamps are persisted as UTC `TIMESTAMPTZ`. Convert incoming instants to UTC at the boundary; never store local wall-clock time for appointments. |
| **Dealership-local business hours** | Each dealership has an IANA timezone (e.g. `Europe/London`) and local `open_time`/`close_time` (`TIME WITHOUT TIME ZONE`, interpreted in the dealership's timezone). A requested slot is valid only if, on the *dealership-local* calendar day, `start_local >= open_time` and `end_local <= close_time`. DST transitions are resolved in the dealership timezone before conversion to UTC. |
| **Half-open intervals** | Everything uses `[start_time, end_time)`: back-to-back appointments (`09:00–10:00`, `10:00–11:00`) do **not** overlap. Overlap predicate is `existing.start_time < new_end AND existing.end_time > new_start`. |
| **Deterministic allocation** | Bay: among active bays of the dealership free over `[start, end)`, choose deterministically (lowest `id ASC`; if a least-busy heuristic is used, tie-break by `id ASC`). Technician: among active technicians of the dealership *qualified* for the requested service (`technician_services`) and free over `[start, end)`, choose the **least busy on that dealership-local day** by count of `CONFIRMED` appointments, tie-break by `id ASC`. Same inputs always yield the same bay/technician assignment. |
| **Upstream auth boundary** | Authentication/authorization is terminated **upstream** (API gateway / the vendor's portal). The service trusts identity/tenant headers forwarded by the gateway and does not implement login. It still validates that the requested `dealershipId` belongs to the caller's authorized dealership scope and that all referenced entities belong to that dealership. No user session or password handling lives in this service. |
| **Cancellation frees resources** | `PATCH /api/v1/appointments/{id}/cancel` transitions a `CONFIRMED` appointment to `CANCELLED`. Because the DB exclusion constraints are **partial** (`WHERE status = 'CONFIRMED'`), a cancelled appointment immediately stops blocking its bay and technician, so the freed slot is bookable again. Cancelling an already-cancelled appointment is idempotent (returns the appointment, no state change). |
| **Buffer config** | **No inter-appointment buffer by default** — contiguous half-open intervals only (`buffer_minutes = 0`). This is an explicit assumption; the design keeps the door open: if a buffer is ever enabled, it is applied by expanding the interval used for allocation and the exclusion constraint (`tstzrange(start - buffer, end + buffer, '[)')`), so the safety guarantee covers the buffered window automatically. Buffers are out of scope for Scenario A. |
| **Idempotency** | `POST /api/v1/appointments` accepts an optional `Idempotency-Key` header. Replaying the same key returns the originally created appointment (HTTP `200`) instead of creating a duplicate (`201` only on first creation). Requests without the header are allowed but cannot be replayed. |
| **Multi-tenancy** | `dealership_id` is the tenant boundary on every business table; every read/write is scoped by dealership. |

---

## 2. Architecture Diagram (Mermaid) + Component Responsibilities

```mermaid
flowchart TB
    Client[Client / Dealer Portal] -->|HTTPS, X-Correlation-Id| GW[Upstream API Gateway<br/>AuthN/AuthZ, tenant scope]
    GW -->|HTTP| API[Unified Service Scheduler API<br/>Spring Boot 3.4 · Java 21]

    subgraph APP["Scheduler API (stateless, horizontally scalable)"]
        direction TB
        WEB[REST Controllers<br/>availability · appointments · cancel]
        DTO[DTO / Validation<br/>Jakarta Bean Validation]
        SVC[Appointment Service<br/>@Transactional · allocation · idempotency]
        REPO[Repositories<br/>Spring Data JPA + pessimistic lock queries]
        ERR[RestControllerAdvice<br/>RFC 7807 ProblemDetail<br/>23P01→409, 23505→replay]
        OBS[Observability Filter<br/>MDC correlationId · Micrometer · OTel]
        WEB --> DTO --> SVC --> REPO
        SVC --> ERR
        OBS -.wraps.-> WEB
    end

    API --> APP

    REPO -->|JDBC / HikariCP| PG[(PostgreSQL 16<br/>btree_gist · EXCLUDE constraints<br/>UNIQUE idempotency_key)]
    FLY[Flyway Migrations] -->|schema| PG

    OBS -->|JSON logs to stdout| LOG[Log aggregation<br/>Loki / ELK / Cloud Logging]
    API -->|/actuator/prometheus| PROM[Prometheus]
    API -.->|"OTLP spans (future path)"| OTEL[OpenTelemetry Collector / tracing backend]
    PROM --> GRAF[Grafana]

    SW[springdoc-openapi<br/>Swagger UI] --- API
```

### Component Responsibilities

| Component | Responsibility |
|---|---|
| **Upstream API Gateway** | Owns authentication/authorization, tenant scoping, and request hardening; injects identity/tenant context and `X-Correlation-Id` (or the service generates one if absent). |
| **REST Controllers** | Map the four endpoints, parse query/body, bind `Idempotency-Key`, return `201/200/404/400/409` responses. Thin — no business logic. |
| **DTO / Validation** | Jakarta Bean Validation for request shapes; enforce required fields, valid dealership/service/vehicle references, `end` after `start`, ISO-8601 UTC instants (or explicit offsets). |
| **Appointment Service** | The unit of correctness: `@Transactional` boundary, deterministic allocation, acquisition of pessimistic locks in the mandated order, idempotency fast-path + conflict handling, cancellation state transition. |
| **Repositories** | Spring Data JPA; custom `@Query` with `SELECT ... FOR UPDATE` on `service_bays` and `technicians` ordered by `id ASC`; availability/conflict queries with the half-open overlap predicate. |
| **`@RestControllerAdvice`** | Translates exceptions to RFC 7807 `ProblemDetail`: PostgreSQL `23P01` → `409 Conflict`; duplicate idempotency `23505` → replay lookup; validation errors → `400`; not found → `404`. |
| **PostgreSQL 16** | System of record and **second (authoritative) layer of double-booking defense** via partial `EXCLUDE USING gist` constraints; owns the `UNIQUE` idempotency key constraint. |
| **Flyway** | Versioned schema migrations, including `CREATE EXTENSION btree_gist`, tables, indexes, and exclusion constraints. |
| **Observability Filter** | Populates MDC `correlationId`, adds it to responses/logs, records metrics and tracing spans around lock acquisition and booking outcomes. |
| **Actuator / Micrometer / springdoc** | `/actuator/health`, `/actuator/prometheus`, and Swagger UI for local documentation. |

---

## 3. Data Flow & Booking Sequence Diagram (Mermaid) highlighting the 2-layer double-booking defense and Idempotency-Key handling

```mermaid
sequenceDiagram
    autonumber
    actor C as Client
    participant GW as API Gateway (auth)
    participant CT as Controller / Mapping
    participant S as AppointmentService (@Transactional)
    participant R as Repository
    participant DB as PostgreSQL 16

    C->>GW: POST /api/v1/appointments<br/>Idempotency-Key: k123<br/>X-Correlation-Id: cid-1
    GW->>CT: forward (tenant/dealership scope + correlationId)
    CT->>S: createAppointment(request, idempotencyKey, dealershipScope)

    Note over S,DB: Idempotency fast-path (read before write)
    alt Idempotency-Key provided
        S->>R: findByIdempotencyKey(k123)
        R->>DB: SELECT * FROM appointments WHERE idempotency_key = 'k123'
        DB-->>R: existing row (if any)
        alt already exists
            R-->>S: existing appointment
            S-->>CT: return existing (no new row)
            CT-->>C: 200 OK (replayed appointment)
        end
    end

    Note over S: Begin transaction
    S->>S: validate slot vs dealership tz + open/close hours (half-open [start,end))
    S->>S: deterministic candidate selection (qualified, active, free)

    Note over S,DB: LAYER 1 — pessimistic row locks, global order, NO SKIP LOCKED
    S->>R: lockCandidateBays(dealershipId, ORDER BY id ASC FOR UPDATE)
    R->>DB: SELECT ... FROM service_bays WHERE ... ORDER BY id ASC FOR UPDATE
    DB-->>R: locked bay rows
    S->>R: lockQualifiedTechnicians(dealershipId, serviceId, ORDER BY id ASC FOR UPDATE)
    R->>DB: SELECT ... FROM technicians ... ORDER BY id ASC FOR UPDATE
    DB-->>R: locked technician rows

    S->>R: compute busy counts / available bays & techs within tx
    R->>DB: overlap query (start < new_end AND end > new_start, status='CONFIRMED')
    DB-->>R: current confirmed slots
    S->>S: pick bay + least-busy qualified technician (tie-break id ASC)

    Note over S,DB: LAYER 2 — DB exclusion constraints are the safety backstop
    S->>R: insert appointment (CONFIRMED, start, end, bay, tech, idempotency_key)
    R->>DB: INSERT INTO appointments (...)
    alt insert succeeds
        DB-->>S: committed
        S-->>CT: created appointment
        CT-->>C: 201 Created + Location (or 200 if replayed)
    else exclusion_violation (SQLState 23P01)
        DB-->>S: 23P01 raised → tx rolled back
        S-->>CT: ConflictException
        CT-->>C: 409 Conflict (ProblemDetail) — bay/technician no longer free
    else duplicate idempotency key (SQLState 23505) — concurrent same key
        DB-->>S: 23505 → tx rolled back
        S->>R: re-read by idempotency_key in fresh tx
        R->>DB: SELECT * FROM appointments WHERE idempotency_key = 'k123'
        DB-->>R: winner's appointment
        S-->>CT: return existing
        CT-->>C: 200 OK (replayed appointment)
    end

    Note over S,DB: Transaction commits on success, rollback on any failure. Locks held for the tx only.
```

**Defense recap**
- **Layer 1 (application):** inside one transaction, lock candidate `service_bays` ordered by `id ASC` **first**, then qualified `technicians` ordered by `id ASC` **second** — a strict global order that prevents deadlocks. `SKIP LOCKED` is deliberately not used (a skipped row must still be considered blocked; we want contention to serialize, not to hide rows).
- **Layer 2 (database):** partial `EXCLUDE USING gist` constraints on `appointments` for `service_bay_id` and `technician_id` over `tstzrange(start_time, end_time, '[)')` `WHERE status = 'CONFIRMED'`. Even if a future code path bypasses Layer 1, the DB refuses any overlapping `CONFIRMED` row and the app maps `23P01` to `409`.

---

## 4. Data Model (7 tables ERD in Mermaid + key PostgreSQL constraints)

```mermaid
erDiagram
    DEALERSHIPS ||--o{ SERVICE_BAYS : "has"
    DEALERSHIPS ||--o{ TECHNICIANS : "employs"
    DEALERSHIPS ||--o{ SERVICES : "offers"
    DEALERSHIPS ||--o{ VEHICLES : "serves"
    DEALERSHIPS ||--o{ APPOINTMENTS : "hosts"
    SERVICES ||--o{ TECHNICIAN_SERVICES : "requires"
    TECHNICIANS ||--o{ TECHNICIAN_SERVICES : "qualified_for"
    SERVICE_BAYS ||--o{ APPOINTMENTS : "assigned_to"
    TECHNICIANS ||--o{ APPOINTMENTS : "assigned_to"
    SERVICES ||--o{ APPOINTMENTS : "booked_as"
    VEHICLES ||--o{ APPOINTMENTS : "booked_for"

    DEALERSHIPS {
        bigint id PK
        text name
        text timezone "IANA tz, e.g. Europe/London"
        time open_time "local business hours"
        time close_time "local business hours"
        timestamptz created_at
    }
    SERVICE_BAYS {
        bigint id PK
        bigint dealership_id FK
        text name
        boolean active
    }
    TECHNICIANS {
        bigint id PK
        bigint dealership_id FK
        text name
        boolean active
    }
    SERVICES {
        bigint id PK
        bigint dealership_id FK
        text name
        integer duration_minutes
    }
    TECHNICIAN_SERVICES {
        bigint technician_id PK,FK
        bigint service_id PK,FK
    }
    VEHICLES {
        bigint id PK
        bigint dealership_id FK
        text make
        text model
        integer model_year
        text vin
        text customer_name
        text customer_contact
    }
    APPOINTMENTS {
        bigint id PK
        bigint dealership_id FK
        bigint service_bay_id FK
        bigint technician_id FK
        bigint service_id FK
        bigint vehicle_id FK
        text status "CONFIRMED | CANCELLED"
        timestamptz start_time
        timestamptz end_time
        text idempotency_key "UNIQUE (nullable)"
        timestamptz created_at
        timestamptz updated_at
        timestamptz cancelled_at
    }
```

### Key PostgreSQL Constraints (Flyway migration)

```sql
CREATE EXTENSION IF NOT EXISTS btree_gist;

-- LAYER 2: partial exclusion constraints — one per bookable resource
ALTER TABLE appointments
  ADD CONSTRAINT appointments_bay_no_overlap
  EXCLUDE USING gist (
    service_bay_id WITH =,
    tstzrange(start_time, end_time, '[)') WITH &&
  ) WHERE (status = 'CONFIRMED');

ALTER TABLE appointments
  ADD CONSTRAINT appointments_technician_no_overlap
  EXCLUDE USING gist (
    technician_id WITH =,
    tstzrange(start_time, end_time, '[)') WITH &&
  ) WHERE (status = 'CONFIRMED');

-- Idempotency: NULLs are distinct in a PG UNIQUE index, so header-less posts still work
ALTER TABLE appointments
  ADD CONSTRAINT appointments_idempotency_key_key UNIQUE (idempotency_key);

ALTER TABLE appointments
  ADD CONSTRAINT appointments_status_check CHECK (status IN ('CONFIRMED','CANCELLED'));

ALTER TABLE appointments
  ADD CONSTRAINT appointments_half_open_check CHECK (end_time > start_time);

-- Uniqueness of qualification pair
ALTER TABLE technician_services
  ADD CONSTRAINT technician_services_pk PRIMARY KEY (technician_id, service_id);

-- Support queries: conflict/lookup by resource + time, and dealership scoping
CREATE INDEX appointments_bay_time_idx   ON appointments (service_bay_id, start_time) WHERE status = 'CONFIRMED';
CREATE INDEX appointments_tech_time_idx  ON appointments (technician_id, start_time) WHERE status = 'CONFIRMED';
CREATE INDEX appointments_dealership_idx ON appointments (dealership_id, start_time);
```

Notes:
- `btree_gist` enables GiST equality (`WITH =`) on scalar FK columns alongside range overlap (`WITH &&`) on `tstzrange`.
- The `EXCLUDE` constraints are **partial** (`WHERE status = 'CONFIRMED'`), so cancelling frees the resource. A cancelled row remains for history/audit.
- Overlap is half-open: `[start, end)` ranges that only touch at a boundary do not conflict in PostgreSQL range `&&`.
- `idempotency_key` is globally unique (a UUID/opaque token supplied by the client); replaying it returns the same appointment.

---

## 5. REST API Contract

Base path: `/api/v1`. All timestamps ISO-8601 with offset/`Z`; stored/returned in UTC. Errors use RFC 7807 `application/problem+json`.

### 5.1 `GET /api/v1/availability`
Query the bookable slots for a service at a dealership over a window.

**Query parameters**

| Param | Required | Description |
|---|---|---|
| `dealershipId` | yes | Dealership scope (validated against tenant) |
| `serviceId` | yes | Service type (duration + required qualification) |
| `from` | yes | Window start (ISO-8601 UTC) |
| `to` | yes | Window end (ISO-8601 UTC) |
| `bayId` | no | Restrict to a specific bay |
| `technicianId` | no | Restrict to a specific technician |

**Response `200 OK`**
```json
{
  "dealershipId": 1,
  "serviceId": 3,
  "timezone": "Europe/London",
  "slots": [
    {
      "startTime": "2026-12-22T09:00:00Z",
      "endTime": "2026-12-22T10:00:00Z",
      "serviceBayId": 2,
      "technicianId": 5
    }
  ]
}
```
Slots are generated by stepping `duration_minutes` across dealership-local operating hours within `[from, to)`, filtering out intervals where no bay or qualified technician is available. (The bay/technician shown are the deterministic assignment that a booking of that slot would receive.)

### 5.2 `POST /api/v1/appointments`
Create a booking. Idempotent under `Idempotency-Key`.

**Headers**: `Idempotency-Key: <opaque-key>` (optional), `X-Correlation-Id: <id>` (optional, echoed/generated).

**Request body**
```json
{
  "dealershipId": 1,
  "serviceId": 3,
  "startTime": "2026-12-22T09:00:00Z",
  "vehicleId": 12
}
```

**Responses**

| Status | Body | Meaning |
|---|---|---|
| `201 Created` | appointment representation | New appointment created; `Location: /api/v1/appointments/{id}` |
| `200 OK` | existing appointment | Idempotent replay of a previously used `Idempotency-Key` (no duplicate created) |
| `400 Bad Request` | `ProblemDetail` | Validation failure, outside operating hours, bad duration, unknown/mismatched references |
| `409 Conflict` | `ProblemDetail` | No resource available / overlap (`23P01`) — bay or technician taken |

**Appointment representation**
```json
{
  "id": 42,
  "dealershipId": 1,
  "serviceId": 3,
  "serviceBayId": 2,
  "technicianId": 5,
  "vehicleId": 12,
  "status": "CONFIRMED",
  "startTime": "2026-12-22T09:00:00Z",
  "endTime": "2026-12-22T10:00:00Z",
  "createdAt": "2026-12-22T08:30:00Z"
}
```

### 5.3 `GET /api/v1/appointments/{id}`
Fetch one appointment by id.

- `200 OK` → appointment representation.
- `404 Not Found` → `ProblemDetail` (or not in caller's dealership scope; do not leak existence across tenants → return `404`).

### 5.4 `PATCH /api/v1/appointments/{id}/cancel`
Cancel a `CONFIRMED` appointment; frees its bay and technician immediately.

- `200 OK` → appointment representation with `"status": "CANCELLED"`, `cancelledAt` set.
- Idempotent: cancelling an already-`CANCELLED` appointment returns `200 OK` with the unchanged cancelled appointment.
- `404 Not Found` → `ProblemDetail` for unknown id / out of tenant scope.
- (Optional future rule: rejecting cancellation of past appointments can return `409 Conflict`; not part of Scenario A.)

---

## 6. Technology Stack & Trade-offs

### Stack
- **Java 21**, **Spring Boot 3.4+**, Maven (`./mvnw`).
- **PostgreSQL 16** + **Flyway**; extension `btree_gist` for exclusion constraints.
- **springdoc-openapi** (Swagger UI), **Actuator** + **Micrometer** (Prometheus), structured JSON logging with `correlationId` in MDC.
- **Docker + Docker Compose** for one-command local run.
- **Testcontainers (PostgreSQL 16)** for all repository/integration/concurrency tests — never H2.

### Why Layer 1 pessimistic row locks + Layer 2 PostgreSQL exclusion constraints

**Chosen approach:** In one `@Transactional` block, acquire `SELECT ... FOR UPDATE` on candidate bays (`ORDER BY id ASC`) then qualified technicians (`ORDER BY id ASC`), compute the deterministic allocation under those locks, insert the `CONFIRMED` appointment, and let the partial `EXCLUDE USING gist` constraints act as the authoritative interlock.

| Alternative | Why not chosen (for the primary defense) |
|---|---|
| **Optimistic locking (version column + retry)** | Optimistic locking protects updates to *existing* rows. Double-booking happens when two transactions *insert* different new rows that conflict via bay/technician + time. There is no existing row to version, so a version column does not detect the conflict; you would need an application-level "read-then-insert" check, which is racy without a DB constraint. Even with retries, high-contention slots produce retry storms. Kept only as a generic pattern for unrelated updates. |
| **`SERIALIZABLE` isolation** | Correct, but relies on the app detecting serialization failures (`40001`) and retrying the whole transaction; under contention it can abort transactions that do not actually conflict (false positives), raising retry complexity and latency. It also does not by itself give a *deterministic* allocation — you still need locks or a careful query. More moving parts than needed. |
| **Redis Redlock (distributed lock)** | Introduces a second datastore and a distributed-consistency problem; lock leases can expire while a slow request is still working (GC pause, network delay), allowing a second writer in — i.e. a safety gap. Redlock is not a linearizable guarantee on its own and does not bind the write. The database is already the source of truth; adding Redis creates dual-write drift and extra failure modes. |
| **Advisory locks (`pg_advisory_xact_lock`)** | Viable DB-only alternative, but it frames the lock around hashed keys rather than the actual rows and requires careful key derivation for bay/technician sets. Row locks on the real `service_bays`/`technicians` rows are simpler to reason about and naturally respect the global order. |
| **Chosen: row locks (Layer 1) + exclusion constraints (Layer 2)** | Locks serialize concurrent bookings that target the same candidate resources, in a fixed `id ASC` order (bay → technician) so deadlocks cannot form, and let us run the deterministic allocation consistently. The partial GiST exclusion constraints are the **authoritative, race-proof backstop inside PostgreSQL** — even a buggy or future code path that skips locking gets a hard DB rejection mapped to `409`. No extra infrastructure; correctness lives at the source of truth; cancellation frees resources automatically because the constraint is partial. |

### Other notable trade-offs
- **Exclusion constraint per resource (two constraints)** rather than one: clearer errors and independent enforcement for bay and technician; the cost is two index checks per insert (negligible at dealership scale).
- **Global strict lock order (bays then technicians)** intentionally avoids `SKIP LOCKED`: we want competing bookings on the last slot to serialize and produce exactly one `201` and the rest `409`, not to silently skip locked rows and obscure availability.
- **Idempotency via `UNIQUE` + exception handling** rather than a separate idempotency store: fewer moving parts; the DB enforces uniqueness atomically. Concurrent duplicate keys race into `23505`, which we resolve by re-reading the winner's row.
- **Stateless API service** so instances can scale horizontally; safety comes from DB locks/constraints, not in-process locks.

---

## 7. Observability & Build for the Future

### Structured JSON logging with `correlationId`
- A servlet filter accepts `X-Correlation-Id` from the gateway or generates a UUID, puts it into MDC, echoes it on the response, and logs every event as JSON (one line per record) with `correlationId`, `dealershipId`, `route`, `outcome`, `durationMs`.
- **MDC cleanup** in a `finally` block to avoid thread-pool leakage.
- Spring Boot 3.4 built-in structured logging (e.g. `logging.structured.format.console=ecs` or logstash encoder) so logs are machine-parseable without custom codecs.
- Booking outcomes are logged as events: `appointment.created`, `appointment.replayed`, `appointment.conflict(23P01)`, `appointment.cancelled`.

### Micrometer + Prometheus
- Expose `/actuator/prometheus` (and `/actuator/health`).
- Custom counters/gauges/timers:
  - `appointments_booked_total{outcome=created|replayed|conflict|invalid}`
  - `appointment_booking_seconds` (timer around the transactional booking path)
  - `appointment_lock_wait_seconds` (time spent acquiring bay/technician row locks)
  - `appointment_idempotency_replays_total`
  - `appointment_exclusion_conflicts_total`
- Alerts: conflict rate spikes, p95 booking latency, lock wait saturation, Hikari connection pool exhaustion.

### OpenTelemetry tracing path
- Add `micrometer-tracing-bridge-otel` + OTLP exporter; trace context (`traceparent`) propagated in from the gateway.
- Spans: `POST /appointments` → `idempotency.lookup` → `tx.begin` → `lock.service_bays` → `lock.technicians` → `allocate` → `insert` → `tx.commit`, with SQL/exception attributes (e.g. SQLState `23P01`). This makes lock contention and conflict hot spots visible end-to-end.
- Tracing is additive to logs/metrics via the shared `correlationId`/trace id.

### Scaling strategy
- **Stateless horizontal scaling:** multiple API replicas behind the gateway/LB; no in-memory state or local locks carry correctness.
- **Contention is per-resource, not global:** row-level locks only cover the candidate bays/technicians; throughput scales with the number of distinct dealerships/bays/technicians. A single dealership's last-slot contention serializes correctly by design.
- **Read path scaling:** availability and `GET` can be served from read replicas if needed (booking writes always go to primary); connection pool sizing (HikariCP) tuned per replica.
- **Data growth:** `appointments` can be partitioned by time (`RANGE` on `start_time`) or dealership if it grows large; partial indexes already keep the hot `CONFIRMED` dataset small. Historical/cancelled rows can be archived without affecting constraints.
- **Future buffer support:** buffer is a configuration extension — expand the interval used for allocation and the exclusion constraints to include prep/cleanup windows without changing the concurrency model.

---

## 8. AI-Assisted Design Process

> Draft notes (to be personalized). Concise record of how GenAI was used to refine the concurrency design and trade-offs.

- **Framing the concurrency question:** prompted a GenAI assistant to compare candidate double-booking defenses (DB exclusion constraints + pessimistic row locks vs optimistic locking vs `SERIALIZABLE` vs Redis Redlock). Used the comparison to pressure-test the choice and to articulate *why* optimistic locking and Redlock are insufficient for insert-time conflicts.
- **Deadlock analysis:** asked GenAI to enumerate deadlock scenarios when two bookings lock overlapping bay and technician sets; this reinforced the strict `ORDER BY id ASC` ordering (bays first, then technicians) and the decision to avoid `SKIP LOCKED`.
- **Interval semantics:** validated the half-open `[start, end)` overlap predicate and the `tstzrange(..., '[)')` usage, including edge cases like adjacent bookings and cancellation freeing resources via partial constraints.
- **Idempotency edge cases:** used GenAI to enumerate concurrent duplicate-key races and settle on `UNIQUE(idempotency_key)` + catching `23505` + re-reading the winner's row, distinct from the `23P01` → `409` mapping.
- **Trade-off writing:** drafted and iterated the trade-off matrix and failure-mode notes with GenAI, then verified the final PostgreSQL syntax (GiST + `btree_gist`, partial exclusion constraints) against documentation/tests before locking the design.
- **Diagrams & docs:** used GenAI to scaffold the Mermaid architecture/sequence/ERD drafts; reviewed and corrected them by hand against `AGENTS.md`.
