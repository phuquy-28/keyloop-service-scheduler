package com.keyloop.scheduler.exception;

public class NoQualifiedTechnicianException extends ApiException {

    public NoQualifiedTechnicianException(String message) {
        super(ErrorCode.NO_QUALIFIED_TECHNICIAN, message);
    }
}
