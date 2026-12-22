package com.keyloop.scheduler.web;

import com.keyloop.scheduler.service.BookingOutcome;
import com.keyloop.scheduler.service.BookingService;
import com.keyloop.scheduler.web.dto.AppointmentResponse;
import com.keyloop.scheduler.web.dto.CreateAppointmentRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

@RestController
@RequestMapping("/api/v1/appointments")
@Tag(name = "Appointments", description = "Create, read and cancel service appointments")
public class AppointmentController {

    private final BookingService bookingService;

    public AppointmentController(BookingService bookingService) {
        this.bookingService = bookingService;
    }

    @PostMapping
    @Operation(summary = "Create an appointment (idempotent under Idempotency-Key)")
    public ResponseEntity<AppointmentResponse> create(
            @Valid @RequestBody CreateAppointmentRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        BookingOutcome outcome = bookingService.createAppointment(
                request.dealershipId(), request.serviceId(), request.startTime(),
                request.vehicleId(), idempotencyKey);
        AppointmentResponse body = AppointmentResponse.from(outcome.appointment());
        if (outcome.created()) {
            URI location = URI.create("/api/v1/appointments/" + outcome.appointment().getId());
            return ResponseEntity.created(location).body(body);
        }
        return ResponseEntity.ok(body);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Fetch an appointment by id within a dealership scope")
    public AppointmentResponse get(@PathVariable Long id, @RequestParam Long dealershipId) {
        return AppointmentResponse.from(bookingService.getAppointment(dealershipId, id));
    }

    @PatchMapping("/{id}/cancel")
    @Operation(summary = "Cancel an appointment (idempotent); frees the bay and technician")
    public AppointmentResponse cancel(@PathVariable Long id, @RequestParam Long dealershipId) {
        return AppointmentResponse.from(bookingService.cancelAppointment(dealershipId, id));
    }
}
