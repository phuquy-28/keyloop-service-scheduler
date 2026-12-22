package com.keyloop.scheduler.exception;

public class NoAvailableBayException extends ApiException {

    public NoAvailableBayException(String message) {
        super(ErrorCode.NO_AVAILABLE_BAY, message);
    }
}
