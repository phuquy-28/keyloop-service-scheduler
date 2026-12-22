package com.keyloop.scheduler.service;

import java.time.Instant;

public record Slot(Instant startTime, Instant endTime, Long serviceBayId, Long technicianId) {
}
