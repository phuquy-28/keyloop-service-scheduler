package com.keyloop.scheduler.integration;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class ConcurrencyIntegrationTest extends AbstractIntegrationTestBase {

    @Test
    void fifteenConcurrentBookingsForLastEvSlotYieldExactlyOneCreated() throws Exception {
        int threads = 15;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);
        List<Future<Integer>> futures = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            final int index = i;
            futures.add(executor.submit(() -> {
                ready.countDown();
                start.await();
                try {
                    HttpHeaders headers = new HttpHeaders();
                    headers.setContentType(MediaType.APPLICATION_JSON);
                    headers.set("Idempotency-Key", "concurrency-key-" + index);
                    String body = "{\"dealershipId\":1,\"serviceId\":3,"
                            + "\"startTime\":\"2026-12-22T09:00:00Z\",\"vehicleId\":2}";
                    ResponseEntity<String> response = restTemplate.exchange(
                            "/api/v1/appointments", HttpMethod.POST,
                            new HttpEntity<>(body, headers), String.class);
                    return response.getStatusCode().value();
                } finally {
                    done.countDown();
                }
            }));
        }

        assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
        start.countDown();
        assertThat(done.await(60, TimeUnit.SECONDS)).isTrue();
        executor.shutdown();
        assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();

        List<Integer> statuses = new ArrayList<>();
        for (Future<Integer> future : futures) {
            statuses.add(future.get());
        }

        long created = statuses.stream().filter(status -> status == 201).count();
        long conflicts = statuses.stream().filter(status -> status == 409).count();
        assertThat(created).isEqualTo(1);
        assertThat(conflicts).isEqualTo(14);

        Integer persisted = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM appointments "
                        + "WHERE dealership_id = 1 AND service_id = 3 AND status = 'CONFIRMED'",
                Integer.class);
        assertThat(persisted).isEqualTo(1);
    }
}
