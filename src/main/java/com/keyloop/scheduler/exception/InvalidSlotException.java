package com.keyloop.scheduler.exception;

public class InvalidSlotException extends ApiException {

    public InvalidSlotException(String message) {
        super(ErrorCode.INVALID_SLOT, message);
    }
}
