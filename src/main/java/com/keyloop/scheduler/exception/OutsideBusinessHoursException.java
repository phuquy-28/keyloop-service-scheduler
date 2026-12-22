package com.keyloop.scheduler.exception;

public class OutsideBusinessHoursException extends ApiException {

    public OutsideBusinessHoursException(String message) {
        super(ErrorCode.OUTSIDE_BUSINESS_HOURS, message);
    }
}
