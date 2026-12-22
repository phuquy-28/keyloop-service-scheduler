package com.keyloop.scheduler.exception;

public class ConcurrentBookingConflictException extends ApiException {

    public ConcurrentBookingConflictException(String message, Throwable cause) {
        super(ErrorCode.CONCURRENT_BOOKING_CONFLICT, message, cause);
    }
}
