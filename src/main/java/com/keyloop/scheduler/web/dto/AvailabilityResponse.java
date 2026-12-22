package com.keyloop.scheduler.web.dto;

import com.keyloop.scheduler.service.AvailabilityWindow;

import java.util.List;

public record AvailabilityResponse(
        Long dealershipId,
        Long serviceId,
        String timezone,
        List<SlotResponse> slots) {

    public static AvailabilityResponse from(AvailabilityWindow window) {
        List<SlotResponse> slots = window.slots().stream()
                .map(slot -> new SlotResponse(
                        slot.startTime(), slot.endTime(), slot.serviceBayId(), slot.technicianId()))
                .toList();
        return new AvailabilityResponse(
                window.dealershipId(), window.serviceId(), window.timezone(), slots);
    }
}
