package com.keyloop.scheduler.web.dto;

import java.time.Instant;

public record SlotResponse(Instant startTime, Instant endTime, Long serviceBayId, Long technicianId) {
}
