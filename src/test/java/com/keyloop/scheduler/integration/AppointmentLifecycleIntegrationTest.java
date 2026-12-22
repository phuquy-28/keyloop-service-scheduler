package com.keyloop.scheduler.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import static org.assertj.core.api.Assertions.assertThat;

class AppointmentLifecycleIntegrationTest extends AbstractIntegrationTestBase {

    @Autowired
    ObjectMapper objectMapper;

    @Test
    void availabilityBookGetCancelFreesSlotAgain() throws Exception {
        // EV Battery Check has exactly one EV bay (2) and one EV technician (Bob = 2).
        JsonNode before = getAvailability(3, "2026-12-22T08:00:00Z", "2026-12-22T10:00:00Z");
        assertThat(hasSlot(before, "2026-12-22T08:45:00Z")).isTrue();

        ResponseEntity<String> created = postAppointment(
                "{\"dealershipId\":1,\"serviceId\":3,\"startTime\":\"2026-12-22T08:45:00Z\",\"vehicleId\":2}",
                "lifecycle-key-1");
        assertThat(created.getStatusCode().value()).isEqualTo(201);
        JsonNode createdJson = objectMapper.readTree(created.getBody());
        long id = createdJson.get("id").asLong();
        assertThat(createdJson.get("status").asText()).isEqualTo("CONFIRMED");
        assertThat(createdJson.get("serviceBayId").asLong()).isEqualTo(2L);
        assertThat(createdJson.get("technicianId").asLong()).isEqualTo(2L);
        assertThat(created.getHeaders().getLocation()).isNotNull();
        assertThat(created.getHeaders().getLocation().getPath())
                .isEqualTo("/api/v1/appointments/" + id);

        // The booked EV slot is now taken (adjacent 08:00-08:45 remains free: half-open intervals).
        JsonNode afterBook = getAvailability(3, "2026-12-22T08:00:00Z", "2026-12-22T10:00:00Z");
        assertThat(hasSlot(afterBook, "2026-12-22T08:45:00Z")).isFalse();
        assertThat(hasSlot(afterBook, "2026-12-22T08:00:00Z")).isTrue();

        ResponseEntity<String> got = restTemplate.getForEntity(
                "/api/v1/appointments/" + id + "?dealershipId=1", String.class);
        assertThat(got.getStatusCode().value()).isEqualTo(200);
        assertThat(objectMapper.readTree(got.getBody()).get("id").asLong()).isEqualTo(id);

        ResponseEntity<String> cancelled = restTemplate.exchange(
                "/api/v1/appointments/" + id + "/cancel?dealershipId=1",
                HttpMethod.PATCH, HttpEntity.EMPTY, String.class);
        assertThat(cancelled.getStatusCode().value()).isEqualTo(200);
        JsonNode cancelledJson = objectMapper.readTree(cancelled.getBody());
        assertThat(cancelledJson.get("status").asText()).isEqualTo("CANCELLED");
        assertThat(cancelledJson.get("cancelledAt").isNull()).isFalse();

        // Cancellation frees the bay and technician: slot is available again.
        JsonNode afterCancel = getAvailability(3, "2026-12-22T08:00:00Z", "2026-12-22T10:00:00Z");
        assertThat(hasSlot(afterCancel, "2026-12-22T08:45:00Z")).isTrue();

        // Cancelling an already-cancelled appointment is idempotent.
        ResponseEntity<String> cancelledAgain = restTemplate.exchange(
                "/api/v1/appointments/" + id + "/cancel?dealershipId=1",
                HttpMethod.PATCH, HttpEntity.EMPTY, String.class);
        assertThat(cancelledAgain.getStatusCode().value()).isEqualTo(200);
        assertThat(objectMapper.readTree(cancelledAgain.getBody()).get("status").asText())
                .isEqualTo("CANCELLED");
    }

    @Test
    void adjacentSlotsDoNotOverlap() throws Exception {
        // Brake Inspection = 60 min; only Alice (tech 1) is qualified; lowest bay id = 1.
        ResponseEntity<String> first = postAppointment(
                "{\"dealershipId\":1,\"serviceId\":2,\"startTime\":\"2026-12-22T09:00:00Z\",\"vehicleId\":1}",
                "adjacent-key-1");
        assertThat(first.getStatusCode().value()).isEqualTo(201);
        JsonNode firstJson = objectMapper.readTree(first.getBody());

        ResponseEntity<String> second = postAppointment(
                "{\"dealershipId\":1,\"serviceId\":2,\"startTime\":\"2026-12-22T10:00:00Z\",\"vehicleId\":1}",
                "adjacent-key-2");
        assertThat(second.getStatusCode().value()).isEqualTo(201);
        JsonNode secondJson = objectMapper.readTree(second.getBody());

        // Same bay and same technician: 09:00-10:00 and 10:00-11:00 are adjacent, not overlapping.
        assertThat(secondJson.get("serviceBayId").asLong())
                .isEqualTo(firstJson.get("serviceBayId").asLong());
        assertThat(secondJson.get("technicianId").asLong())
                .isEqualTo(firstJson.get("technicianId").asLong());

        Integer persisted = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM appointments WHERE dealership_id = 1 AND service_id = 2 AND status = 'CONFIRMED'",
                Integer.class);
        assertThat(persisted).isEqualTo(2);
    }

    @Test
    void evServiceUsesEvBayAndQualifiedTechnicianAndRejectsOverlap() throws Exception {
        ResponseEntity<String> created = postAppointment(
                "{\"dealershipId\":1,\"serviceId\":3,\"startTime\":\"2026-12-22T10:00:00Z\",\"vehicleId\":2}",
                "ev-key-1");
        assertThat(created.getStatusCode().value()).isEqualTo(201);
        JsonNode json = objectMapper.readTree(created.getBody());
        assertThat(json.get("serviceBayId").asLong()).isEqualTo(2L);
        assertThat(json.get("technicianId").asLong()).isEqualTo(2L);

        ResponseEntity<String> conflict = postAppointment(
                "{\"dealershipId\":1,\"serviceId\":3,\"startTime\":\"2026-12-22T10:00:00Z\",\"vehicleId\":2}",
                "ev-key-2");
        assertThat(conflict.getStatusCode().value()).isEqualTo(409);
        JsonNode problem = objectMapper.readTree(conflict.getBody());
        assertThat(problem.get("code").asText()).isEqualTo("NO_AVAILABLE_BAY");
        assertThat(problem.get("status").asInt()).isEqualTo(409);
    }

    @Test
    void brakeInspectionFailsWhenOnlyQualifiedTechnicianIsBusy() throws Exception {
        // Alice is the only Brake Inspection technician.
        ResponseEntity<String> first = postAppointment(
                "{\"dealershipId\":1,\"serviceId\":2,\"startTime\":\"2026-12-22T11:00:00Z\",\"vehicleId\":1}",
                "skill-key-1");
        assertThat(first.getStatusCode().value()).isEqualTo(201);

        // A second brake inspection at the same time has a free bay (bay 2) but no free qualified tech.
        ResponseEntity<String> conflict = postAppointment(
                "{\"dealershipId\":1,\"serviceId\":2,\"startTime\":\"2026-12-22T11:00:00Z\",\"vehicleId\":1}",
                "skill-key-2");
        assertThat(conflict.getStatusCode().value()).isEqualTo(409);
        assertThat(objectMapper.readTree(conflict.getBody()).get("code").asText())
                .isEqualTo("NO_QUALIFIED_TECHNICIAN");
    }

    @Test
    void outsideBusinessHoursReturns400ProblemDetail() throws Exception {
        ResponseEntity<String> response = postAppointment(
                "{\"dealershipId\":1,\"serviceId\":1,\"startTime\":\"2026-12-22T20:00:00Z\",\"vehicleId\":1}",
                null);
        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(objectMapper.readTree(response.getBody()).get("code").asText())
                .isEqualTo("OUTSIDE_BUSINESS_HOURS");
    }

    @Test
    void validationFailureReturns400ProblemDetail() throws Exception {
        ResponseEntity<String> response = postAppointment(
                "{\"dealershipId\":1,\"serviceId\":1,\"startTime\":\"2026-12-22T09:00:00Z\"}",
                null);
        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(objectMapper.readTree(response.getBody()).get("code").asText())
                .isEqualTo("VALIDATION_FAILED");
    }

    @Test
    void unknownAppointmentReturns404ProblemDetail() throws Exception {
        ResponseEntity<String> response = restTemplate.getForEntity(
                "/api/v1/appointments/999999?dealershipId=1", String.class);
        assertThat(response.getStatusCode().value()).isEqualTo(404);
        assertThat(objectMapper.readTree(response.getBody()).get("code").asText())
                .isEqualTo("RESOURCE_NOT_FOUND");
    }

    private JsonNode getAvailability(long serviceId, String from, String to) throws Exception {
        String url = "/api/v1/availability?dealershipId=1&serviceId=" + serviceId
                + "&from=" + from + "&to=" + to;
        ResponseEntity<String> response = restTemplate.getForEntity(url, String.class);
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        return objectMapper.readTree(response.getBody());
    }

    private boolean hasSlot(JsonNode availability, String startTime) {
        for (JsonNode slot : availability.get("slots")) {
            if (startTime.equals(slot.get("startTime").asText())) {
                return true;
            }
        }
        return false;
    }

    private ResponseEntity<String> postAppointment(String body, String idempotencyKey) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (idempotencyKey != null) {
            headers.set("Idempotency-Key", idempotencyKey);
        }
        return restTemplate.exchange("/api/v1/appointments", HttpMethod.POST,
                new HttpEntity<>(body, headers), String.class);
    }
}
