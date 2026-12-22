package com.keyloop.scheduler.service;

import com.keyloop.scheduler.domain.Dealership;
import com.keyloop.scheduler.exception.InvalidSlotException;
import com.keyloop.scheduler.exception.OutsideBusinessHoursException;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;

@Component
public class BusinessHoursValidator {

    /**
     * Validates that [start, end) falls within the dealership's local operating hours on a single local day.
     */
    public void validate(Dealership dealership, Instant start, Instant end) {
        if (!end.isAfter(start)) {
            throw new InvalidSlotException("Appointment end must be after start");
        }
        ZoneId zone = ZoneId.of(dealership.getTimezone());
        ZonedDateTime startLocal = start.atZone(zone);
        ZonedDateTime endLocal = end.atZone(zone);

        if (!startLocal.toLocalDate().equals(endLocal.toLocalDate())) {
            throw new InvalidSlotException("Appointment must be within a single dealership-local day");
        }

        LocalTime openTime = dealership.getOpenTime();
        LocalTime closeTime = dealership.getCloseTime();
        if (startLocal.toLocalTime().isBefore(openTime) || endLocal.toLocalTime().isAfter(closeTime)) {
            throw new OutsideBusinessHoursException(
                    "Appointment " + start + " - " + end + " is outside dealership operating hours "
                            + openTime + " - " + closeTime + " (" + dealership.getTimezone() + ")");
        }
    }

    /**
     * UTC instant of the start of the dealership-local calendar day containing {@code at}.
     */
    public Instant localDayStart(Dealership dealership, Instant at) {
        ZoneId zone = ZoneId.of(dealership.getTimezone());
        return at.atZone(zone).toLocalDate().atStartOfDay(zone).toInstant();
    }

    /**
     * UTC instant of the start of the day after the dealership-local calendar day containing {@code at}.
     */
    public Instant localDayEnd(Dealership dealership, Instant at) {
        ZoneId zone = ZoneId.of(dealership.getTimezone());
        return at.atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant();
    }
}
