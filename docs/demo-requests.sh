#!/usr/bin/env bash
# Unified Service Scheduler — ready-to-run demo requests (Keyloop Scenario A).
# Run against a fresh stack (docker compose up -d --build).
#
# Seed ids (numeric, from V2__seed_data.sql):
#   dealership 1 = Keyloop Motors London (Europe/London, 08:00-18:00)
#   services  1 = Oil Change (30m), 2 = Brake Inspection (60m), 3 = EV Battery Check (45m, requires EV)
#   bays      1 = Standard, 2 = EV
#   technicians 1 = Alice (Oil Change, Brake Inspection), 2 = Bob (Oil Change, EV Battery Check)
#   vehicles  1 = Toyota Corolla, 2 = Tesla Model 3
#
# Deterministic UUIDs (from README.md) used as Idempotency-Key / X-Correlation-Id.

set -euo pipefail

BASE_URL="${BASE_URL:-http://localhost:8080}"

KEY_OIL_CHANGE="11111111-1111-4111-8111-111111111111"
KEY_EV_CONFLICT="22222222-2222-4222-8222-222222222222"
KEY_EV_SUCCESS="33333333-3333-4333-8333-333333333333"
CORRELATION_ID="44444444-4444-4444-8444-444444444444"

echo "== 1. Availability: Oil Change, dealership 1, 2026-12-22 08:00-12:00 UTC =="
curl -sS -i "$BASE_URL/api/v1/availability?dealershipId=1&serviceId=1&from=2026-12-22T08:00:00Z&to=2026-12-22T12:00:00Z"

echo; echo "== 2. Create appointment: Oil Change at 09:00 (expect 201; bay 1 + Alice) =="
curl -sS -i -X POST "$BASE_URL/api/v1/appointments" \
  -H "Content-Type: application/json" \
  -H "Idempotency-Key: $KEY_OIL_CHANGE" \
  -H "X-Correlation-Id: $CORRELATION_ID" \
  -d '{"dealershipId":1,"serviceId":1,"startTime":"2026-12-22T09:00:00Z","vehicleId":1}'

echo; echo "== 3. Replay the same Idempotency-Key (expect 200, same appointment id) =="
curl -sS -i -X POST "$BASE_URL/api/v1/appointments" \
  -H "Content-Type: application/json" \
  -H "Idempotency-Key: $KEY_OIL_CHANGE" \
  -d '{"dealershipId":1,"serviceId":1,"startTime":"2026-12-22T09:00:00Z","vehicleId":1}'

echo; echo "== 4. Read appointment 1 (dealershipId=1) =="
curl -sS -i "$BASE_URL/api/v1/appointments/1?dealershipId=1"

echo; echo "== 5. Brake Inspection at 09:00 with Alice busy (expect 409 NO_QUALIFIED_TECHNICIAN) =="
curl -sS -i -X POST "$BASE_URL/api/v1/appointments" \
  -H "Content-Type: application/json" \
  -d '{"dealershipId":1,"serviceId":2,"startTime":"2026-12-22T09:00:00Z","vehicleId":1}'

echo; echo "== 6. EV Battery Check at 10:00 (expect 201; EV bay 2 + Bob) =="
curl -sS -i -X POST "$BASE_URL/api/v1/appointments" \
  -H "Content-Type: application/json" \
  -H "Idempotency-Key: $KEY_EV_SUCCESS" \
  -d '{"dealershipId":1,"serviceId":3,"startTime":"2026-12-22T10:00:00Z","vehicleId":2}'

echo; echo "== 7. Second EV Battery Check at same slot (expect 409 NO_AVAILABLE_BAY) =="
curl -sS -i -X POST "$BASE_URL/api/v1/appointments" \
  -H "Content-Type: application/json" \
  -H "Idempotency-Key: $KEY_EV_CONFLICT" \
  -d '{"dealershipId":1,"serviceId":3,"startTime":"2026-12-22T10:00:00Z","vehicleId":2}'

echo; echo "== 8. Cancel appointment 1 (expect 200, status CANCELLED; frees bay + Alice) =="
curl -sS -i -X PATCH "$BASE_URL/api/v1/appointments/1/cancel?dealershipId=1"

echo; echo "== 9. Cancel appointment 1 again (expect 200, unchanged CANCELLED) =="
curl -sS -i -X PATCH "$BASE_URL/api/v1/appointments/1/cancel?dealershipId=1"

echo; echo "== 10. Outside business hours: 20:00 UTC (expect 400 OUTSIDE_BUSINESS_HOURS) =="
curl -sS -i -X POST "$BASE_URL/api/v1/appointments" \
  -H "Content-Type: application/json" \
  -d '{"dealershipId":1,"serviceId":1,"startTime":"2026-12-22T20:00:00Z","vehicleId":1}'

echo; echo "== 11. Bean Validation failure: missing vehicleId (expect 400 VALIDATION_FAILED) =="
curl -sS -i -X POST "$BASE_URL/api/v1/appointments" \
  -H "Content-Type: application/json" \
  -d '{"dealershipId":1,"serviceId":1,"startTime":"2026-12-22T09:00:00Z"}'

echo
