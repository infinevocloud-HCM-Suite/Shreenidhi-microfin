package com.shreenidhi.microfin.common.error;

import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;

/** Base runtime exception mapped to RFC 9457 Problem Details with a stable error code. */
public abstract class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final String code;
    private final List<FieldValidationError> errors;

    protected ApiException(HttpStatus status, String code, String detail) {
        this(status, code, detail, List.of());
    }

    protected ApiException(HttpStatus status, String code, String detail, List<FieldValidationError> errors) {
        super(detail);
        this.status = status;
        this.code = code;
        this.errors = errors == null ? List.of() : List.copyOf(errors);
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getCode() {
        return code;
    }

    public List<FieldValidationError> getErrors() {
        return errors;
    }

    /** Extra Problem Details members for this error (for example a recomputed amount); none by default. */
    public Map<String, Object> getProperties() {
        return Map.of();
    }
}

