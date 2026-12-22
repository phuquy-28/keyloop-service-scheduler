package com.keyloop.scheduler.service;

import com.keyloop.scheduler.domain.ServiceBay;
import com.keyloop.scheduler.domain.Technician;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Deterministic allocation policy:
 * - bay: lowest id ASC
 * - technician: least busy on the dealership-local day, tie-break lowest id ASC
 */
@Component
public class AllocationPolicy {

    public Optional<ServiceBay> selectBay(List<ServiceBay> freeBays) {
        return freeBays.stream()
                .min(Comparator.comparing(ServiceBay::getId));
    }

    public Optional<Technician> selectTechnician(List<Technician> freeTechnicians, Map<Long, Long> busyCounts) {
        return freeTechnicians.stream()
                .min(Comparator
                        .comparingLong((Technician t) -> busyCounts.getOrDefault(t.getId(), 0L))
                        .thenComparing(Technician::getId));
    }
}
