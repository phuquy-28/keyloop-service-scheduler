package com.keyloop.scheduler.repository;

import com.keyloop.scheduler.domain.Technician;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface TechnicianRepository extends JpaRepository<Technician, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from Technician t "
            + "where t.dealershipId = :dealershipId and t.active = true "
            + "and exists (select 1 from TechnicianService ts where ts.technicianId = t.id and ts.serviceId = :serviceId) "
            + "order by t.id asc")
    List<Technician> lockQualifiedTechnicians(@Param("dealershipId") Long dealershipId,
                                              @Param("serviceId") Long serviceId);

    @Query("select t from Technician t "
            + "where t.dealershipId = :dealershipId and t.active = true "
            + "and exists (select 1 from TechnicianService ts where ts.technicianId = t.id and ts.serviceId = :serviceId) "
            + "order by t.id asc")
    List<Technician> findQualifiedTechnicians(@Param("dealershipId") Long dealershipId,
                                              @Param("serviceId") Long serviceId);
}
