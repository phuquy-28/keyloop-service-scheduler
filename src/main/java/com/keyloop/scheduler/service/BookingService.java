package com.keyloop.scheduler.service;

import com.keyloop.scheduler.domain.Appointment;
import com.keyloop.scheduler.exception.ApiException;
import com.keyloop.scheduler.exception.ConcurrentBookingConflictException;
import com.keyloop.scheduler.exception.ErrorCode;
import com.keyloop.scheduler.exception.ResourceNotFoundException;
import com.keyloop.scheduler.repository.AppointmentRepository;
import com.keyloop.scheduler.support.SqlStateUtils;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Optional;

/**
 * Orchestrates booking use-cases. Deliberately NOT @Transactional so database exceptions
 * from the transactional write path can be caught after rollback:
 * - SQLState 23P01 (exclusion_violation) -> CONCURRENT_BOOKING_CONFLICT (409)
 * - SQLState 23505 (unique_violation) with Idempotency-Key -> replay of the winning row
 */
@Service
public class BookingService {

    private static final Logger log = LoggerFactory.getLogger(BookingService.class);

    private static final String ATTEMPTS_METRIC = "scheduler.booking.attempts";
    private static final String DURATION_METRIC = "scheduler.booking.duration";

    private final BookingTransactionService bookingTransactionService;
    private final AppointmentRepository appointmentRepository;
    private final MeterRegistry meterRegistry;
    private final Timer bookingDuration;

    public BookingService(BookingTransactionService bookingTransactionService,
                          AppointmentRepository appointmentRepository,
                          MeterRegistry meterRegistry) {
        this.bookingTransactionService = bookingTransactionService;
        this.appointmentRepository = appointmentRepository;
        this.meterRegistry = meterRegistry;
        this.bookingDuration = Timer.builder(DURATION_METRIC)
                .description("Time spent creating an appointment")
                .register(meterRegistry);
    }

    public BookingOutcome createAppointment(Long dealershipId, Long serviceId, Instant startTime,
                                            Long vehicleId, String idempotencyKey) {
        Timer.Sample sample = Timer.start(meterRegistry);
        try {
            boolean hasKey = idempotencyKey != null && !idempotencyKey.isBlank();

            // Idempotency fast-path: replay returns the existing appointment without writing.
            if (hasKey) {
                Optional<Appointment> existing =
                        appointmentRepository.findByDealershipIdAndIdempotencyKey(dealershipId, idempotencyKey);
                if (existing.isPresent()) {
                    recordAttempt("replayed");
                    log.info("appointment.replayed appointmentId={} dealershipId={} serviceId={} idempotencyKey={}",
                            existing.get().getId(), dealershipId, serviceId, idempotencyKey);
                    return new BookingOutcome(existing.get(), false);
                }
            }

            try {
                Appointment created = bookingTransactionService.create(
                        dealershipId, serviceId, startTime, vehicleId, idempotencyKey);
                recordAttempt("created");
                log.info("appointment.created appointmentId={} dealershipId={} serviceId={} bayId={} technicianId={} startTime={} endTime={} idempotencyKey={}",
                        created.getId(), dealershipId, serviceId, created.getServiceBayId(),
                        created.getTechnicianId(), created.getStartTime(), created.getEndTime(), idempotencyKey);
                return new BookingOutcome(created, true);
            } catch (DataAccessException ex) {
                String sqlState = SqlStateUtils.extract(ex);
                if (SqlStateUtils.EXCLUSION_VIOLATION.equals(sqlState)) {
                    recordAttempt("conflict");
                    log.warn("appointment.conflict dealershipId={} serviceId={} startTime={} sqlState=23P01",
                            dealershipId, serviceId, startTime);
                    throw new ConcurrentBookingConflictException("Requested slot is no longer available", ex);
                }
                if (SqlStateUtils.UNIQUE_VIOLATION.equals(sqlState) && hasKey) {
                    // Concurrent request with the same Idempotency-Key won the race; replay its row.
                    Appointment winner = appointmentRepository
                            .findByDealershipIdAndIdempotencyKey(dealershipId, idempotencyKey)
                            .orElseThrow(() -> ex);
                    recordAttempt("replayed");
                    log.info("appointment.replayed appointmentId={} dealershipId={} serviceId={} idempotencyKey={} resolvedFromUniqueViolation=true",
                            winner.getId(), dealershipId, serviceId, idempotencyKey);
                    return new BookingOutcome(winner, false);
                }
                recordAttempt("error");
                throw ex;
            } catch (ApiException ex) {
                recordAttempt(outcomeFor(ex.getCode()));
                log.warn("appointment.rejected code={} dealershipId={} serviceId={} startTime={} detail={}",
                        ex.getCode(), dealershipId, serviceId, startTime, ex.getMessage());
                throw ex;
            }
        } finally {
            sample.stop(bookingDuration);
        }
    }

    public Appointment getAppointment(Long dealershipId, Long appointmentId) {
        return appointmentRepository.findByIdAndDealershipId(appointmentId, dealershipId)
                .orElseThrow(() -> new ResourceNotFoundException("Appointment not found: " + appointmentId));
    }

    public Appointment cancelAppointment(Long dealershipId, Long appointmentId) {
        Appointment cancelled = bookingTransactionService.cancel(dealershipId, appointmentId);
        log.info("appointment.cancelled appointmentId={} dealershipId={} status={} bayId={} technicianId={}",
                cancelled.getId(), dealershipId, cancelled.getStatus(),
                cancelled.getServiceBayId(), cancelled.getTechnicianId());
        return cancelled;
    }

    private void recordAttempt(String outcome) {
        meterRegistry.counter(ATTEMPTS_METRIC, "outcome", outcome).increment();
    }

    private static String outcomeFor(ErrorCode code) {
        return switch (code) {
            case NO_AVAILABLE_BAY -> "no_bay";
            case NO_QUALIFIED_TECHNICIAN -> "no_tech";
            case CONCURRENT_BOOKING_CONFLICT -> "conflict";
            case OUTSIDE_BUSINESS_HOURS, INVALID_SLOT, VALIDATION_FAILED -> "invalid";
            case RESOURCE_NOT_FOUND -> "not_found";
            case INTERNAL_ERROR -> "error";
        };
    }
}
