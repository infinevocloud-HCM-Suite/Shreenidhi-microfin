package com.shreenidhi.microfin.common.error;

import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;

/** Base runtime exception mapped to RFC 9457 Problem Details with a stable error code. */
public abstract class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final String code;
    private final List<FieldValidationError> errors;
    private final Map<String, Object> properties;

    protected ApiException(HttpStatus status, String code, String detail) {
        this(status, code, detail, List.of(), Map.of());
    }

    protected ApiException(HttpStatus status, String code, String detail, List<FieldValidationError> errors) {
        this(status, code, detail, errors, Map.of());
    }

    protected ApiException(
        HttpStatus status,
        String code,
        String detail,
        List<FieldValidationError> errors,
        Map<String, Object> properties
    ) {
        super(detail);
        this.status = status;
        this.code = code;
        this.errors = errors == null ? List.of() : List.copyOf(errors);
        this.properties = properties == null ? Map.of() : Map.copyOf(properties);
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

    public Map<String, Object> getProperties() {
        return properties;
    }
}

