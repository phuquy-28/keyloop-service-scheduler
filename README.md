# Unified Service Scheduler (Keyloop Scenario A)

Backend service for querying availability, booking, reading and cancelling dealership service appointments.

## Run locally

```bash
docker compose up --build
```

- API: `http://localhost:8080`
- Swagger UI: `http://localhost:8080/swagger-ui.html`
- Health: `http://localhost:8080/actuator/health`
- Prometheus: `http://localhost:8080/actuator/prometheus`

## Seed data (deterministic ids)

Migration `V2__seed_data.sql` seeds:

| Entity | Ids |
|---|---|
| Dealership | `1` — Keyloop Motors London (`Europe/London`, 08:00–18:00) |
| Services | `1` Oil Change (30m), `2` Brake Inspection (60m), `3` EV Battery Check (45m) |
| Bays | `1` Standard, `2` EV (`supports_ev = true`) |
| Technicians | `1` Alice Nguyen (Oil Change, Brake Inspection), `2` Bob Patel (Oil Change, EV Battery Check) |
| Vehicles | `1` Toyota Corolla (John Smith), `2` Tesla Model 3 (Jane Doe) |

## Deterministic UUIDs for demo requests

Use these fixed UUIDs as `Idempotency-Key` / `X-Correlation-Id` values so repeated demo runs are reproducible:

| Purpose | UUID |
|---|---|
| Booking 1 — idempotency key | `11111111-1111-4111-8111-111111111111` |
| Booking 2 — idempotency key | `22222222-2222-4222-8222-222222222222` |
| Replay / conflict demo — idempotency key | `33333333-3333-4333-8333-333333333333` |
| Correlation id | `44444444-4444-4444-8444-444444444444` |

## Sample requests

```bash
# Availability for an Oil Change at dealership 1 on 2026-12-22 (UTC window)
curl "http://localhost:8080/api/v1/availability?dealershipId=1&serviceId=1&from=2026-12-22T08:00:00Z&to=2026-12-22T12:00:00Z"

# Create an appointment (idempotent under Idempotency-Key)
curl -i -X POST "http://localhost:8080/api/v1/appointments" \
  -H "Content-Type: application/json" \
  -H "Idempotency-Key: 11111111-1111-4111-8111-111111111111" \
  -H "X-Correlation-Id: 44444444-4444-4444-8444-444444444444" \
  -d '{"dealershipId":1,"serviceId":1,"startTime":"2026-12-22T09:00:00Z","vehicleId":1}'

# Replay the same Idempotency-Key -> 200 with the original appointment
curl -i -X POST "http://localhost:8080/api/v1/appointments" \
  -H "Content-Type: application/json" \
  -H "Idempotency-Key: 11111111-1111-4111-8111-111111111111" \
  -d '{"dealershipId":1,"serviceId":1,"startTime":"2026-12-22T09:00:00Z","vehicleId":1}'

# Read an appointment (scoped by dealership)
curl "http://localhost:8080/api/v1/appointments/1?dealershipId=1"

# Cancel an appointment (frees bay + technician immediately; idempotent)
curl -i -X PATCH "http://localhost:8080/api/v1/appointments/1/cancel?dealershipId=1"
```

See `docs/demo-requests.sh` and `docs/requests.http` for the full demo flow.
