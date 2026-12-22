package com.keyloop.scheduler.exception;

import org.springframework.http.HttpStatus;

public enum ErrorCode {

    NO_AVAILABLE_BAY(HttpStatus.CONFLICT, "No available service bay"),
    NO_QUALIFIED_TECHNICIAN(HttpStatus.CONFLICT, "No qualified technician"),
    CONCURRENT_BOOKING_CONFLICT(HttpStatus.CONFLICT, "Concurrent booking conflict"),
    OUTSIDE_BUSINESS_HOURS(HttpStatus.BAD_REQUEST, "Outside business hours"),
    INVALID_SLOT(HttpStatus.BAD_REQUEST, "Invalid slot"),
    VALIDATION_FAILED(HttpStatus.BAD_REQUEST, "Validation failed"),
    RESOURCE_NOT_FOUND(HttpStatus.NOT_FOUND, "Resource not found"),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "Internal server error");

    private final HttpStatus status;
    private final String title;

    ErrorCode(HttpStatus status, String title) {
        this.status = status;
        this.title = title;
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getTitle() {
        return title;
    }
}
