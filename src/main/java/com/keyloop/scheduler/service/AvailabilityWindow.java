package com.keyloop.scheduler.service;

import java.util.List;

public record AvailabilityWindow(Long dealershipId, Long serviceId, String timezone, List<Slot> slots) {
}
