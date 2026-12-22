package com.keyloop.scheduler.service;

import com.keyloop.scheduler.domain.ServiceBay;
import com.keyloop.scheduler.domain.Technician;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AllocationPolicyTest {

    private final AllocationPolicy policy = new AllocationPolicy();

    @Test
    void selectsLowestBayIdDeterministically() {
        ServiceBay bay3 = bay(3L);
        ServiceBay bay1 = bay(1L);
        ServiceBay bay2 = bay(2L);

        assertThat(policy.selectBay(List.of(bay3, bay2, bay1)))
                .contains(bay1);
    }

    @Test
    void selectsLeastBusyTechnicianTieBreakByIdAsc() {
        Technician tech1 = technician(1L);
        Technician tech2 = technician(2L);
        Technician tech3 = technician(3L);

        Map<Long, Long> busyCounts = Map.of(
                1L, 2L,
                2L, 1L,
                3L, 1L);

        // Tech 2 and 3 are both least busy (1); tie-break picks the lower id (2).
        assertThat(policy.selectTechnician(List.of(tech3, tech1, tech2), busyCounts))
                .contains(tech2);
    }

    @Test
    void returnsEmptyWhenNoCandidates() {
        assertThat(policy.selectBay(List.of())).isEmpty();
        assertThat(policy.selectTechnician(List.of(), Map.of())).isEmpty();
    }

    private ServiceBay bay(Long id) {
        ServiceBay bay = new ServiceBay();
        bay.setId(id);
        return bay;
    }

    private Technician technician(Long id) {
        Technician technician = new Technician();
        technician.setId(id);
        return technician;
    }
}
