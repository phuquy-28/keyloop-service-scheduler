package com.keyloop.scheduler.service;

import com.keyloop.scheduler.domain.Appointment;

public record BookingOutcome(Appointment appointment, boolean created) {
}
