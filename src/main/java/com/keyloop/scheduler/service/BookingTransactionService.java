package com.keyloop.scheduler.service;

import com.keyloop.scheduler.domain.Appointment;
import com.keyloop.scheduler.domain.AppointmentStatus;
import com.keyloop.scheduler.domain.Dealership;
import com.keyloop.scheduler.domain.ServiceBay;
import com.keyloop.scheduler.domain.ServiceType;
import com.keyloop.scheduler.domain.Technician;
import com.keyloop.scheduler.domain.Vehicle;
import com.keyloop.scheduler.exception.NoAvailableBayException;
import com.keyloop.scheduler.exception.NoQualifiedTechnicianException;
import com.keyloop.scheduler.exception.ResourceNotFoundException;
import com.keyloop.scheduler.repository.AppointmentRepository;
import com.keyloop.scheduler.repository.DealershipRepository;
import com.keyloop.scheduler.repository.ServiceBayRepository;
import com.keyloop.scheduler.repository.ServiceTypeRepository;
import com.keyloop.scheduler.repository.TechnicianRepository;
import com.keyloop.scheduler.repository.VehicleRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Owns the transactional write paths. Kept as a separate bean so the orchestrating
 * {@link BookingService} can catch database exceptions (23P01 / 23505) after the
 * transaction has been rolled back cleanly and then act in a fresh transaction.
 */
@Service
public class BookingTransactionService {

    private final DealershipRepository dealershipRepository;
    private final ServiceTypeRepository serviceTypeRepository;
    private final VehicleRepository vehicleRepository;
    private final ServiceBayRepository serviceBayRepository;
    private final TechnicianRepository technicianRepository;
    private final AppointmentRepository appointmentRepository;
    private final BusinessHoursValidator businessHoursValidator;
    private final ResourceAvailabilityEvaluator availabilityEvaluator;
    private final AllocationPolicy allocationPolicy;

    public BookingTransactionService(DealershipRepository dealershipRepository,
                                     ServiceTypeRepository serviceTypeRepository,
                                     VehicleRepository vehicleRepository,
                                     ServiceBayRepository serviceBayRepository,
                                     TechnicianRepository technicianRepository,
                                     AppointmentRepository appointmentRepository,
                                     BusinessHoursValidator businessHoursValidator,
                                     ResourceAvailabilityEvaluator availabilityEvaluator,
                                     AllocationPolicy allocationPolicy) {
        this.dealershipRepository = dealershipRepository;
        this.serviceTypeRepository = serviceTypeRepository;
        this.vehicleRepository = vehicleRepository;
        this.serviceBayRepository = serviceBayRepository;
        this.technicianRepository = technicianRepository;
        this.appointmentRepository = appointmentRepository;
        this.businessHoursValidator = businessHoursValidator;
        this.availabilityEvaluator = availabilityEvaluator;
        this.allocationPolicy = allocationPolicy;
    }

    @Transactional
    public Appointment create(Long dealershipId, Long serviceId, Instant startTime, Long vehicleId,
                              String idempotencyKey) {
        Dealership dealership = dealershipRepository.findById(dealershipId)
                .orElseThrow(() -> new ResourceNotFoundException("Dealership not found: " + dealershipId));
        ServiceType serviceType = serviceTypeRepository.findByIdAndDealershipId(serviceId, dealershipId)
                .orElseThrow(() -> new ResourceNotFoundException("Service not found: " + serviceId));
        Vehicle vehicle = vehicleRepository.findByIdAndDealershipId(vehicleId, dealershipId)
                .orElseThrow(() -> new ResourceNotFoundException("Vehicle not found: " + vehicleId));

        Instant endTime = startTime.plus(Duration.ofMinutes(serviceType.getDurationMinutes()));
        businessHoursValidator.validate(dealership, startTime, endTime);

        // LAYER 1: pessimistic row locks in strict global order — bays (id ASC) FIRST,
        // then qualified technicians (id ASC) SECOND. No SKIP LOCKED.
        List<ServiceBay> candidateBays =
                serviceBayRepository.lockCandidateBays(dealershipId, serviceType.isRequiresEv());
        List<Technician> candidateTechnicians =
                technicianRepository.lockQualifiedTechnicians(dealershipId, serviceId);

        List<ServiceBay> freeBays = availabilityEvaluator.freeBays(candidateBays, startTime, endTime);
        ServiceBay bay = allocationPolicy.selectBay(freeBays)
                .orElseThrow(() -> new NoAvailableBayException(
                        "No service bay available for the requested slot"));

        List<Technician> freeTechnicians =
                availabilityEvaluator.freeTechnicians(candidateTechnicians, startTime, endTime);
        Instant dayStart = businessHoursValidator.localDayStart(dealership, startTime);
        Instant dayEnd = businessHoursValidator.localDayEnd(dealership, startTime);
        Map<Long, Long> busyCounts = availabilityEvaluator.busyCountsOnLocalDay(
                freeTechnicians.stream().map(Technician::getId).toList(), dayStart, dayEnd);
        Technician technician = allocationPolicy.selectTechnician(freeTechnicians, busyCounts)
                .orElseThrow(() -> new NoQualifiedTechnicianException(
                        "No qualified technician available for the requested slot"));

        Instant now = Instant.now();
        Appointment appointment = new Appointment();
        appointment.setDealershipId(dealershipId);
        appointment.setServiceBayId(bay.getId());
        appointment.setTechnicianId(technician.getId());
        appointment.setServiceId(serviceId);
        appointment.setVehicleId(vehicleId);
        appointment.setStatus(AppointmentStatus.CONFIRMED);
        appointment.setStartTime(startTime);
        appointment.setEndTime(endTime);
        appointment.setIdempotencyKey(idempotencyKey);
        appointment.setCreatedAt(now);
        appointment.setUpdatedAt(now);

        // LAYER 2: partial EXCLUDE USING gist constraints enforce no overlap as a backstop.
        return appointmentRepository.saveAndFlush(appointment);
    }

    @Transactional
    public Appointment cancel(Long dealershipId, Long appointmentId) {
        Appointment appointment = appointmentRepository.findByIdAndDealershipId(appointmentId, dealershipId)
                .orElseThrow(() -> new ResourceNotFoundException("Appointment not found: " + appointmentId));
        if (appointment.getStatus() == AppointmentStatus.CANCELLED) {
            return appointment;
        }
        Instant now = Instant.now();
        appointment.setStatus(AppointmentStatus.CANCELLED);
        appointment.setCancelledAt(now);
        appointment.setUpdatedAt(now);
        return appointmentRepository.saveAndFlush(appointment);
    }
}
