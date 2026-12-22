package com.keyloop.scheduler.web;

import com.keyloop.scheduler.service.AvailabilityService;
import com.keyloop.scheduler.service.AvailabilityWindow;
import com.keyloop.scheduler.web.dto.AvailabilityResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

@RestController
@RequestMapping("/api/v1/availability")
@Tag(name = "Availability", description = "Query bookable service slots")
public class AvailabilityController {

    private final AvailabilityService availabilityService;

    public AvailabilityController(AvailabilityService availabilityService) {
        this.availabilityService = availabilityService;
    }

    @GetMapping
    @Operation(summary = "Query available slots for a service at a dealership over a UTC window")
    public AvailabilityResponse getAvailability(
            @RequestParam Long dealershipId,
            @RequestParam Long serviceId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to) {
        AvailabilityWindow window = availabilityService.availability(dealershipId, serviceId, from, to);
        return AvailabilityResponse.from(window);
    }
}
