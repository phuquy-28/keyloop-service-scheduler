package com.keyloop.scheduler.repository;

import com.keyloop.scheduler.domain.ServiceType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface ServiceTypeRepository extends JpaRepository<ServiceType, Long> {

    Optional<ServiceType> findByIdAndDealershipId(Long id, Long dealershipId);
}
