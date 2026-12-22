package com.keyloop.scheduler.repository;

import com.keyloop.scheduler.domain.ServiceBay;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface ServiceBayRepository extends JpaRepository<ServiceBay, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from ServiceBay b "
            + "where b.dealershipId = :dealershipId and b.active = true "
            + "and (:requiresEv = false or b.supportsEv = true) "
            + "order by b.id asc")
    List<ServiceBay> lockCandidateBays(@Param("dealershipId") Long dealershipId,
                                       @Param("requiresEv") boolean requiresEv);

    @Query("select b from ServiceBay b "
            + "where b.dealershipId = :dealershipId and b.active = true "
            + "and (:requiresEv = false or b.supportsEv = true) "
            + "order by b.id asc")
    List<ServiceBay> findCandidateBays(@Param("dealershipId") Long dealershipId,
                                       @Param("requiresEv") boolean requiresEv);
}
