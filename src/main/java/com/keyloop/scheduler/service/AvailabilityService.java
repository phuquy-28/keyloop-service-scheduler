package com.keyloop.scheduler.service;

import com.keyloop.scheduler.domain.Dealership;
import com.keyloop.scheduler.domain.ServiceBay;
import com.keyloop.scheduler.domain.ServiceType;
import com.keyloop.scheduler.domain.Technician;
import com.keyloop.scheduler.exception.InvalidSlotException;
import com.keyloop.scheduler.exception.ResourceNotFoundException;
import com.keyloop.scheduler.repository.DealershipRepository;
import com.keyloop.scheduler.repository.ServiceBayRepository;
import com.keyloop.scheduler.repository.ServiceTypeRepository;
import com.keyloop.scheduler.repository.TechnicianRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
public class AvailabilityService {

    private final DealershipRepository dealershipRepository;
    private final ServiceTypeRepository serviceTypeRepository;
    private final ServiceBayRepository serviceBayRepository;
    private final TechnicianRepository technicianRepository;
    private final ResourceAvailabilityEvaluator availabilityEvaluator;
    private final AllocationPolicy allocationPolicy;
    private final BusinessHoursValidator businessHoursValidator;

    public AvailabilityService(DealershipRepository dealershipRepository,
                               ServiceTypeRepository serviceTypeRepository,
                               ServiceBayRepository serviceBayRepository,
                               TechnicianRepository technicianRepository,
                               ResourceAvailabilityEvaluator availabilityEvaluator,
                               AllocationPolicy allocationPolicy,
                               BusinessHoursValidator businessHoursValidator) {
        this.dealershipRepository = dealershipRepository;
        this.serviceTypeRepository = serviceTypeRepository;
        this.serviceBayRepository = serviceBayRepository;
        this.technicianRepository = technicianRepository;
        this.availabilityEvaluator = availabilityEvaluator;
        this.allocationPolicy = allocationPolicy;
        this.businessHoursValidator = businessHoursValidator;
    }

    @Transactional(readOnly = true)
    public AvailabilityWindow availability(Long dealershipId, Long serviceId, Instant from, Instant to) {
        if (!to.isAfter(from)) {
            throw new InvalidSlotException("Availability window end must be after start");
        }
        Dealership dealership = dealershipRepository.findById(dealershipId)
                .orElseThrow(() -> new ResourceNotFoundException("Dealership not found: " + dealershipId));
        ServiceType serviceType = serviceTypeRepository.findByIdAndDealershipId(serviceId, dealershipId)
                .orElseThrow(() -> new ResourceNotFoundException("Service not found: " + serviceId));

        ZoneId zone = ZoneId.of(dealership.getTimezone());
        List<ServiceBay> candidateBays =
                serviceBayRepository.findCandidateBays(dealershipId, serviceType.isRequiresEv());
        List<Technician> candidateTechnicians =
                technicianRepository.findQualifiedTechnicians(dealershipId, serviceId);

        Duration duration = Duration.ofMinutes(serviceType.getDurationMinutes());
        List<Slot> slots = new ArrayList<>();

        LocalDate firstDate = from.atZone(zone).toLocalDate();
        LocalDate lastDate = to.atZone(zone).toLocalDate();
        for (LocalDate date = firstDate; !date.isAfter(lastDate); date = date.plusDays(1)) {
            ZonedDateTime cursor = date.atTime(dealership.getOpenTime()).atZone(zone);
            ZonedDateTime close = date.atTime(dealership.getCloseTime()).atZone(zone);

            while (!cursor.plus(duration).isAfter(close)) {
                Instant start = cursor.toInstant();
                Instant end = cursor.plus(duration).toInstant();
                cursor = cursor.plus(duration);

                if (start.isBefore(from) || end.isAfter(to)) {
                    continue;
                }

                List<ServiceBay> freeBays = availabilityEvaluator.freeBays(candidateBays, start, end);
                Optional<ServiceBay> bay = allocationPolicy.selectBay(freeBays);
                if (bay.isEmpty()) {
                    continue;
                }

                List<Technician> freeTechnicians =
                        availabilityEvaluator.freeTechnicians(candidateTechnicians, start, end);
                Instant dayStart = businessHoursValidator.localDayStart(dealership, start);
                Instant dayEnd = businessHoursValidator.localDayEnd(dealership, start);
                Map<Long, Long> busyCounts = availabilityEvaluator.busyCountsOnLocalDay(
                        freeTechnicians.stream().map(Technician::getId).toList(), dayStart, dayEnd);
                Optional<Technician> technician = allocationPolicy.selectTechnician(freeTechnicians, busyCounts);
                if (technician.isEmpty()) {
                    continue;
                }

                slots.add(new Slot(start, end, bay.get().getId(), technician.get().getId()));
            }
        }

        return new AvailabilityWindow(dealershipId, serviceId, dealership.getTimezone(), slots);
    }
}
