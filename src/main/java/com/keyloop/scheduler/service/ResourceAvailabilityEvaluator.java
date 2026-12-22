package com.keyloop.scheduler.service;

import com.keyloop.scheduler.domain.AppointmentStatus;
import com.keyloop.scheduler.domain.ServiceBay;
import com.keyloop.scheduler.domain.Technician;
import com.keyloop.scheduler.repository.AppointmentRepository;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Evaluates which candidate resources are free over a half-open interval [start, end)
 * and how busy technician candidates are on a dealership-local day.
 */
@Component
public class ResourceAvailabilityEvaluator {

    private final AppointmentRepository appointmentRepository;

    public ResourceAvailabilityEvaluator(AppointmentRepository appointmentRepository) {
        this.appointmentRepository = appointmentRepository;
    }

    public List<ServiceBay> freeBays(List<ServiceBay> candidates, Instant start, Instant end) {
        List<ServiceBay> free = new ArrayList<>();
        for (ServiceBay bay : candidates) {
            boolean busy = !appointmentRepository
                    .findOverlappingForBay(bay.getId(), AppointmentStatus.CONFIRMED, end, start)
                    .isEmpty();
            if (!busy) {
                free.add(bay);
            }
        }
        return free;
    }

    public List<Technician> freeTechnicians(List<Technician> candidates, Instant start, Instant end) {
        List<Technician> free = new ArrayList<>();
        for (Technician technician : candidates) {
            boolean busy = !appointmentRepository
                    .findOverlappingForTechnician(technician.getId(), AppointmentStatus.CONFIRMED, end, start)
                    .isEmpty();
            if (!busy) {
                free.add(technician);
            }
        }
        return free;
    }

    public Map<Long, Long> busyCountsOnLocalDay(Collection<Long> technicianIds, Instant dayStart, Instant dayEnd) {
        Map<Long, Long> counts = new HashMap<>();
        if (technicianIds == null || technicianIds.isEmpty()) {
            return counts;
        }
        List<Object[]> rows = appointmentRepository.countConfirmedByTechniciansOnLocalDay(
                technicianIds, AppointmentStatus.CONFIRMED, dayStart, dayEnd);
        for (Object[] row : rows) {
            counts.put(((Number) row[0]).longValue(), ((Number) row[1]).longValue());
        }
        return counts;
    }
}
