package com.keyloop.scheduler.domain;

import java.io.Serializable;
import java.util.Objects;

public class TechnicianServiceId implements Serializable {

    private Long technicianId;
    private Long serviceId;

    public TechnicianServiceId() {
    }

    public TechnicianServiceId(Long technicianId, Long serviceId) {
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
        if (!(o instanceof TechnicianServiceId other)) {
            return false;
        }
        return Objects.equals(technicianId, other.technicianId) && Objects.equals(serviceId, other.serviceId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(technicianId, serviceId);
    }
}
