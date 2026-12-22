package com.keyloop.scheduler.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;

import java.util.Objects;

@Entity
@Table(name = "technician_services")
@IdClass(TechnicianServiceId.class)
public class TechnicianService {

    @Id
    @Column(name = "technician_id", nullable = false)
    private Long technicianId;

    @Id
    @Column(name = "service_id", nullable = false)
    private Long serviceId;

    public TechnicianService() {
    }

    public TechnicianService(Long technicianId, Long serviceId) {
        this.technicianId = technicianId;
        this.serviceId = serviceId;
    }

    public Long getTechnicianId() {
        return technicianId;
    }

    public void setTechnicianId(Long technicianId) {
        this.technicianId = technicianId;
    }

    public Long getServiceId() {
        return serviceId;
    }

    public void setServiceId(Long serviceId) {
        this.serviceId = serviceId;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof TechnicianService other)) {
            return false;
        }
        return Objects.equals(technicianId, other.technicianId) && Objects.equals(serviceId, other.serviceId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(technicianId, serviceId);
    }
}
