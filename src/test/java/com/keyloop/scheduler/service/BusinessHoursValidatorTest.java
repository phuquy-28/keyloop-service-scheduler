package com.keyloop.scheduler.service;

import com.keyloop.scheduler.domain.Dealership;
import com.keyloop.scheduler.exception.InvalidSlotException;
import com.keyloop.scheduler.exception.OutsideBusinessHoursException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalTime;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BusinessHoursValidatorTest {

    private BusinessHoursValidator validator;
    private Dealership dealership;

    @BeforeEach
    void setUp() {
        validator = new BusinessHoursValidator();
        dealership = new Dealership();
        dealership.setId(1L);
        dealership.setName("Keyloop Motors London");
        dealership.setTimezone("Europe/London");
        dealership.setOpenTime(LocalTime.of(8, 0));
        dealership.setCloseTime(LocalTime.of(18, 0));
    }

    @Test
    void allowsSlotWithinOperatingHours() {
        Instant start = Instant.parse("2026-12-22T09:00:00Z");
        Instant end = Instant.parse("2026-12-22T10:00:00Z");

        assertThatCode(() -> validator.validate(dealership, start, end)).doesNotThrowAnyException();
    }

    @Test
    void allowsSlotStartingExactlyAtOpenTime() {
        Instant start = Instant.parse("2026-12-22T08:00:00Z");
        Instant end = Instant.parse("2026-12-22T08:30:00Z");

        assertThatCode(() -> validator.validate(dealership, start, end)).doesNotThrowAnyException();
    }

    @Test
    void allowsSlotEndingExactlyAtCloseTime() {
        Instant start = Instant.parse("2026-12-22T17:30:00Z");
        Instant end = Instant.parse("2026-12-22T18:00:00Z");

        assertThatCode(() -> validator.validate(dealership, start, end)).doesNotThrowAnyException();
    }

    @Test
    void rejectsSlotStartingBeforeOpenTime() {
        Instant start = Instant.parse("2026-12-22T07:59:00Z");
        Instant end = Instant.parse("2026-12-22T08:29:00Z");

        assertThatThrownBy(() -> validator.validate(dealership, start, end))
                .isInstanceOf(OutsideBusinessHoursException.class);
    }

    @Test
    void rejectsSlotEndingAfterCloseTime() {
        Instant start = Instant.parse("2026-12-22T17:45:00Z");
        Instant end = Instant.parse("2026-12-22T18:15:00Z");

        assertThatThrownBy(() -> validator.validate(dealership, start, end))
                .isInstanceOf(OutsideBusinessHoursException.class);
    }

    @Test
    void rejectsEndNotAfterStart() {
        Instant start = Instant.parse("2026-12-22T09:00:00Z");
        Instant same = Instant.parse("2026-12-22T09:00:00Z");
        Instant before = Instant.parse("2026-12-22T08:30:00Z");

        assertThatThrownBy(() -> validator.validate(dealership, start, same))
                .isInstanceOf(InvalidSlotException.class);
        assertThatThrownBy(() -> validator.validate(dealership, start, before))
                .isInstanceOf(InvalidSlotException.class);
    }

    @Test
    void rejectsSlotSpanningTwoLocalDays() {
        Instant start = Instant.parse("2026-12-22T09:00:00Z");
        Instant end = Instant.parse("2026-12-23T09:00:00Z");

        assertThatThrownBy(() -> validator.validate(dealership, start, end))
                .isInstanceOf(InvalidSlotException.class);
    }

    @Test
    void resolvesDaylightSavingTimeInDealershipTimezone() {
        // Europe/London is BST (UTC+1) in July, so 07:00Z == 08:00 local (open time).
        Instant summerOpen = Instant.parse("2026-07-22T07:00:00Z");
        Instant summerOpenEnd = Instant.parse("2026-07-22T07:30:00Z");
        assertThatCode(() -> validator.validate(dealership, summerOpen, summerOpenEnd))
                .doesNotThrowAnyException();

        // 06:59Z == 07:59 local, one minute before open.
        Instant summerTooEarly = Instant.parse("2026-07-22T06:59:00Z");
        assertThatThrownBy(() -> validator.validate(dealership, summerTooEarly, summerOpenEnd))
                .isInstanceOf(OutsideBusinessHoursException.class);
    }
}
