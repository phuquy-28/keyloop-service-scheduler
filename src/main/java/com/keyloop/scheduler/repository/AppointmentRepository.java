package com.keyloop.scheduler.repository;

import com.keyloop.scheduler.domain.Appointment;
import com.keyloop.scheduler.domain.AppointmentStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface AppointmentRepository extends JpaRepository<Appointment, Long> {

    Optional<Appointment> findByIdAndDealershipId(Long id, Long dealershipId);

    Optional<Appointment> findByDealershipIdAndIdempotencyKey(Long dealershipId, String idempotencyKey);

    /**
     * Half-open overlap for a bay: existing.start_time < newEnd AND existing.end_time > newStart.
     */
    @Query("select a from Appointment a "
            + "where a.serviceBayId = :bayId and a.status = :status "
            + "and a.startTime < :newEnd and a.endTime > :newStart")
    List<Appointment> findOverlappingForBay(@Param("bayId") Long bayId,
                                            @Param("status") AppointmentStatus status,
                                            @Param("newEnd") Instant newEnd,
                                            @Param("newStart") Instant newStart);

    /**
     * Half-open overlap for a technician: existing.start_time < newEnd AND existing.end_time > newStart.
     */
    @Query("select a from Appointment a "
            + "where a.technicianId = :technicianId and a.status = :status "
            + "and a.startTime < :newEnd and a.endTime > :newStart")
    List<Appointment> findOverlappingForTechnician(@Param("technicianId") Long technicianId,
                                                   @Param("status") AppointmentStatus status,
                                                   @Param("newEnd") Instant newEnd,
                                                   @Param("newStart") Instant newStart);

    /**
     * Count CONFIRMED appointments starting on the dealership-local day [dayStart, dayEnd) per technician.
     */
    @Query("select a.technicianId, count(a) from Appointment a "
            + "where a.technicianId in :technicianIds and a.status = :status "
            + "and a.startTime >= :dayStart and a.startTime < :dayEnd "
            + "group by a.technicianId")
    List<Object[]> countConfirmedByTechniciansOnLocalDay(@Param("technicianIds") Collection<Long> technicianIds,
                                                         @Param("status") AppointmentStatus status,
                                                         @Param("dayStart") Instant dayStart,
                                                         @Param("dayEnd") Instant dayEnd);
}
