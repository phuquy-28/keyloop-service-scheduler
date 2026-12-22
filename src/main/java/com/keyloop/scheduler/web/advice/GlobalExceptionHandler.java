package com.keyloop.scheduler.web.advice;

import com.keyloop.scheduler.exception.ApiException;
import com.keyloop.scheduler.exception.ErrorCode;
import com.keyloop.scheduler.support.SqlStateUtils;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ProblemDetail> handleApiException(ApiException ex) {
        return problem(ex.getCode(), ex.getMessage());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ProblemDetail> handleValidation(MethodArgumentNotValidException ex) {
        List<Map<String, String>> errors = ex.getBindingResult().getFieldErrors().stream()
                .map(this::fieldError)
                .toList();
        return problem(ErrorCode.VALIDATION_FAILED, "Request validation failed",
                Map.<String, Object>of("errors", errors));
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<ProblemDetail> handleHandlerMethodValidation(HandlerMethodValidationException ex) {
        return problem(ErrorCode.VALIDATION_FAILED, "Request validation failed");
    }

    @ExceptionHandler({
            MissingServletRequestParameterException.class,
            MethodArgumentTypeMismatchException.class,
            HttpMessageNotReadableException.class
    })
    public ResponseEntity<ProblemDetail> handleBadRequest(Exception ex) {
        return problem(ErrorCode.VALIDATION_FAILED, ex.getMessage());
    }

    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<ProblemDetail> handleDataAccess(DataAccessException ex) {
        String sqlState = SqlStateUtils.extract(ex);
        if (SqlStateUtils.EXCLUSION_VIOLATION.equals(sqlState)) {
            return problem(ErrorCode.CONCURRENT_BOOKING_CONFLICT, "Requested slot is no longer available");
        }
        return problem(ErrorCode.INTERNAL_ERROR, "Unexpected persistence error");
    }

    private Map<String, String> fieldError(FieldError error) {
        Map<String, String> field = new LinkedHashMap<>();
        field.put("field", error.getField());
        field.put("message", error.getDefaultMessage());
        return field;
    }

    private ResponseEntity<ProblemDetail> problem(ErrorCode code, String detail) {
        return problem(code, detail, Map.of());
    }

    private ResponseEntity<ProblemDetail> problem(ErrorCode code, String detail, Map<String, Object> extra) {
        ProblemDetail problemDetail = ProblemDetail.forStatusAndDetail(code.getStatus(), detail);
        problemDetail.setTitle(code.getTitle());
        problemDetail.setType(URI.create("urn:scheduler:error:" + code.name()));
        problemDetail.setProperty("code", code.name());
        extra.forEach(problemDetail::setProperty);
        return ResponseEntity.status(code.getStatus())
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(problemDetail);
    }
}
