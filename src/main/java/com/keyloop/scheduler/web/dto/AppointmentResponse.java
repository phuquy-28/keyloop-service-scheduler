package com.keyloop.scheduler.web.dto;

import com.keyloop.scheduler.domain.Appointment;
import com.keyloop.scheduler.domain.AppointmentStatus;

import java.time.Instant;

public record AppointmentResponse(
        Long id,
        Long dealershipId,
        Long serviceId,
        Long serviceBayId,
        Long technicianId,
        Long vehicleId,
        AppointmentStatus status,
        Instant startTime,
        Instant endTime,
        Instant createdAt,
        Instant cancelledAt) {

    public static AppointmentResponse from(Appointment appointment) {
        return new AppointmentResponse(
                appointment.getId(),
                appointment.getDealershipId(),
                appointment.getServiceId(),
                appointment.getServiceBayId(),
                appointment.getTechnicianId(),
                appointment.getVehicleId(),
                appointment.getStatus(),
                appointment.getStartTime(),
                appointment.getEndTime(),
                appointment.getCreatedAt(),
                appointment.getCancelledAt());
    }
}
