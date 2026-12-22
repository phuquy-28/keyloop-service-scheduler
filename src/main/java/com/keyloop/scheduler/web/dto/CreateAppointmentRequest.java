package com.keyloop.scheduler.web.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.time.Instant;

public record CreateAppointmentRequest(
        @NotNull @Positive Long dealershipId,
        @NotNull @Positive Long serviceId,
        @NotNull Instant startTime,
        @NotNull @Positive Long vehicleId) {
}
