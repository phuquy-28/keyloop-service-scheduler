package com.keyloop.scheduler.service;

import com.keyloop.scheduler.domain.Appointment;
import com.keyloop.scheduler.domain.AppointmentStatus;
import com.keyloop.scheduler.domain.Dealership;
import com.keyloop.scheduler.domain.ServiceBay;
import com.keyloop.scheduler.domain.ServiceType;
import com.keyloop.scheduler.domain.Technician;
import com.keyloop.scheduler.domain.Vehicle;
import com.keyloop.scheduler.exception.ErrorCode;
import com.keyloop.scheduler.exception.NoAvailableBayException;
import com.keyloop.scheduler.exception.NoQualifiedTechnicianException;
import com.keyloop.scheduler.exception.OutsideBusinessHoursException;
import com.keyloop.scheduler.repository.AppointmentRepository;
import com.keyloop.scheduler.repository.DealershipRepository;
import com.keyloop.scheduler.repository.ServiceBayRepository;
import com.keyloop.scheduler.repository.ServiceTypeRepository;
import com.keyloop.scheduler.repository.TechnicianRepository;
import com.keyloop.scheduler.repository.VehicleRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BookingTransactionServiceTest {

    private static final Long DEALERSHIP_ID = 1L;
    private static final Long SERVICE_ID = 3L;
    private static final Long VEHICLE_ID = 2L;
    private static final Instant START = Instant.parse("2026-12-22T09:00:00Z");
    private static final Instant END = START.plus(Duration.ofMinutes(45));
    private static final Instant DAY_START = Instant.parse("2026-12-22T00:00:00Z");
    private static final Instant DAY_END = Instant.parse("2026-12-23T00:00:00Z");

    private DealershipRepository dealershipRepository;
    private ServiceTypeRepository serviceTypeRepository;
    private VehicleRepository vehicleRepository;
    private ServiceBayRepository serviceBayRepository;
    private TechnicianRepository technicianRepository;
    private AppointmentRepository appointmentRepository;
    private BusinessHoursValidator businessHoursValidator;
    private ResourceAvailabilityEvaluator availabilityEvaluator;
    private AllocationPolicy allocationPolicy;
    private BookingTransactionService service;

    private Dealership dealership;
    private ServiceType evServiceType;
    private Vehicle vehicle;
    private ServiceBay evBay;
    private Technician bob;

    @BeforeEach
    void setUp() {
        dealershipRepository = mock(DealershipRepository.class);
        serviceTypeRepository = mock(ServiceTypeRepository.class);
        vehicleRepository = mock(VehicleRepository.class);
        serviceBayRepository = mock(ServiceBayRepository.class);
        technicianRepository = mock(TechnicianRepository.class);
        appointmentRepository = mock(AppointmentRepository.class);
        businessHoursValidator = mock(BusinessHoursValidator.class);
        availabilityEvaluator = mock(ResourceAvailabilityEvaluator.class);
        allocationPolicy = mock(AllocationPolicy.class);

        service = new BookingTransactionService(
                dealershipRepository, serviceTypeRepository, vehicleRepository,
                serviceBayRepository, technicianRepository, appointmentRepository,
                businessHoursValidator, availabilityEvaluator, allocationPolicy);

        dealership = new Dealership();
        dealership.setId(DEALERSHIP_ID);
        dealership.setTimezone("Europe/London");
        dealership.setOpenTime(LocalTime.of(8, 0));
        dealership.setCloseTime(LocalTime.of(18, 0));

        evServiceType = new ServiceType();
        evServiceType.setId(SERVICE_ID);
        evServiceType.setDealershipId(DEALERSHIP_ID);
        evServiceType.setName("EV Battery Check");
        evServiceType.setDurationMinutes(45);
        evServiceType.setRequiresEv(true);

        vehicle = new Vehicle();
        vehicle.setId(VEHICLE_ID);
        vehicle.setDealershipId(DEALERSHIP_ID);

        evBay = new ServiceBay();
        evBay.setId(2L);
        evBay.setDealershipId(DEALERSHIP_ID);
        evBay.setSupportsEv(true);
        evBay.setActive(true);

        bob = new Technician();
        bob.setId(2L);
        bob.setDealershipId(DEALERSHIP_ID);
        bob.setName("Bob Patel");
        bob.setActive(true);
    }

    private void stubLookups() {
        when(dealershipRepository.findById(DEALERSHIP_ID)).thenReturn(Optional.of(dealership));
        when(serviceTypeRepository.findByIdAndDealershipId(SERVICE_ID, DEALERSHIP_ID))
                .thenReturn(Optional.of(evServiceType));
        when(vehicleRepository.findByIdAndDealershipId(VEHICLE_ID, DEALERSHIP_ID))
                .thenReturn(Optional.of(vehicle));
    }

    @Test
    void assignsEvBayAndQualifiedTechnicianInMandatedLockOrder() {
        stubLookups();
        when(serviceBayRepository.lockCandidateBays(DEALERSHIP_ID, true)).thenReturn(List.of(evBay));
        when(technicianRepository.lockQualifiedTechnicians(DEALERSHIP_ID, SERVICE_ID)).thenReturn(List.of(bob));
        when(availabilityEvaluator.freeBays(anyList(), any(), any())).thenReturn(List.of(evBay));
        when(availabilityEvaluator.freeTechnicians(anyList(), any(), any())).thenReturn(List.of(bob));
        when(businessHoursValidator.localDayStart(any(), any())).thenReturn(DAY_START);
        when(businessHoursValidator.localDayEnd(any(), any())).thenReturn(DAY_END);
        when(availabilityEvaluator.busyCountsOnLocalDay(anyCollection(), any(), any())).thenReturn(Map.of());
        when(allocationPolicy.selectBay(anyList())).thenReturn(Optional.of(evBay));
        when(allocationPolicy.selectTechnician(anyList(), anyMap())).thenReturn(Optional.of(bob));
        when(appointmentRepository.saveAndFlush(any(Appointment.class))).thenAnswer(invocation -> {
            Appointment appointment = invocation.getArgument(0);
            appointment.setId(7L);
            return appointment;
        });

        Appointment result = service.create(DEALERSHIP_ID, SERVICE_ID, START, VEHICLE_ID, "key-evt");

        assertThat(result.getId()).isEqualTo(7L);
        assertThat(result.getDealershipId()).isEqualTo(DEALERSHIP_ID);
        assertThat(result.getServiceId()).isEqualTo(SERVICE_ID);
        assertThat(result.getServiceBayId()).isEqualTo(2L);
        assertThat(result.getTechnicianId()).isEqualTo(2L);
        assertThat(result.getVehicleId()).isEqualTo(VEHICLE_ID);
        assertThat(result.getStatus()).isEqualTo(AppointmentStatus.CONFIRMED);
        assertThat(result.getStartTime()).isEqualTo(START);
        assertThat(result.getEndTime()).isEqualTo(END);
        assertThat(result.getIdempotencyKey()).isEqualTo("key-evt");

        // LAYER 1 lock order: bays first, then qualified technicians.
        InOrder lockOrder = inOrder(serviceBayRepository, technicianRepository);
        lockOrder.verify(serviceBayRepository).lockCandidateBays(DEALERSHIP_ID, true);
        lockOrder.verify(technicianRepository).lockQualifiedTechnicians(DEALERSHIP_ID, SERVICE_ID);
        verify(appointmentRepository).saveAndFlush(any(Appointment.class));
    }

    @Test
    void rejectsEvServiceWhenNoEvCapableBayIsAvailable() {
        stubLookups();
        when(serviceBayRepository.lockCandidateBays(anyLong(), anyBoolean())).thenReturn(List.of());
        when(technicianRepository.lockQualifiedTechnicians(anyLong(), anyLong())).thenReturn(List.of(bob));
        when(availabilityEvaluator.freeBays(anyList(), any(), any())).thenReturn(List.of());
        when(allocationPolicy.selectBay(anyList())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.create(DEALERSHIP_ID, SERVICE_ID, START, VEHICLE_ID, null))
                .isInstanceOf(NoAvailableBayException.class)
                .extracting(ex -> ((NoAvailableBayException) ex).getCode())
                .isEqualTo(ErrorCode.NO_AVAILABLE_BAY);
    }

    @Test
    void rejectsWhenNoQualifiedTechnicianIsAvailable() {
        stubLookups();
        when(serviceBayRepository.lockCandidateBays(anyLong(), anyBoolean())).thenReturn(List.of(evBay));
        when(technicianRepository.lockQualifiedTechnicians(anyLong(), anyLong())).thenReturn(List.of());
        when(availabilityEvaluator.freeBays(anyList(), any(), any())).thenReturn(List.of(evBay));
        when(allocationPolicy.selectBay(anyList())).thenReturn(Optional.of(evBay));
        when(availabilityEvaluator.freeTechnicians(anyList(), any(), any())).thenReturn(List.of());
        when(allocationPolicy.selectTechnician(anyList(), anyMap())).thenReturn(Optional.empty());
        when(businessHoursValidator.localDayStart(any(), any())).thenReturn(DAY_START);
        when(businessHoursValidator.localDayEnd(any(), any())).thenReturn(DAY_END);
        when(availabilityEvaluator.busyCountsOnLocalDay(anyCollection(), any(), any())).thenReturn(Map.of());

        assertThatThrownBy(() -> service.create(DEALERSHIP_ID, SERVICE_ID, START, VEHICLE_ID, null))
                .isInstanceOf(NoQualifiedTechnicianException.class)
                .extracting(ex -> ((NoQualifiedTechnicianException) ex).getCode())
                .isEqualTo(ErrorCode.NO_QUALIFIED_TECHNICIAN);
    }

    @Test
    void propagatesOutsideBusinessHoursFromValidator() {
        stubLookups();
        doThrow(new OutsideBusinessHoursException("outside hours"))
                .when(businessHoursValidator).validate(any(), any(), any());

        assertThatThrownBy(() -> service.create(DEALERSHIP_ID, SERVICE_ID, START, VEHICLE_ID, null))
                .isInstanceOf(OutsideBusinessHoursException.class)
                .extracting(ex -> ((OutsideBusinessHoursException) ex).getCode())
                .isEqualTo(ErrorCode.OUTSIDE_BUSINESS_HOURS);
    }
}
