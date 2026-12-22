package com.keyloop.scheduler.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class ConcurrentIdempotencyIntegrationTest extends AbstractIntegrationTestBase {

    @Autowired
    ObjectMapper objectMapper;

    @Test
    void fiveConcurrentRequestsWithSameIdempotencyKeyReturnSameAppointment() throws Exception {
        int threads = 5;
        String key = "idem-concurrent-key";
        String body = "{\"dealershipId\":1,\"serviceId\":1,"
                + "\"startTime\":\"2026-12-22T09:00:00Z\",\"vehicleId\":1}";

        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<ResponseEntity<String>>> futures = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            futures.add(executor.submit(() -> {
                ready.countDown();
                start.await();
                HttpHeaders headers = new HttpHeaders();
                headers.setContentType(MediaType.APPLICATION_JSON);
                headers.set("Idempotency-Key", key);
                return restTemplate.exchange("/api/v1/appointments", HttpMethod.POST,
                        new HttpEntity<>(body, headers), String.class);
            }));
        }

        assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
        start.countDown();
        executor.shutdown();
        assertThat(executor.awaitTermination(60, TimeUnit.SECONDS)).isTrue();

        int createdCount = 0;
        Set<Long> appointmentIds = new HashSet<>();
        for (Future<ResponseEntity<String>> future : futures) {
            ResponseEntity<String> response = future.get();
            int status = response.getStatusCode().value();
            assertThat(status).isIn(200, 201);
            if (status == 201) {
                createdCount++;
            }
            appointmentIds.add(objectMapper.readTree(response.getBody()).get("id").asLong());
        }

        assertThat(createdCount).isEqualTo(1);
        assertThat(appointmentIds).hasSize(1);
        assertThat(appointmentIds.iterator().next()).isNotNull();

        Integer persisted = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM appointments WHERE idempotency_key = ?", Integer.class, key);
        assertThat(persisted).isEqualTo(1);
    }
}
