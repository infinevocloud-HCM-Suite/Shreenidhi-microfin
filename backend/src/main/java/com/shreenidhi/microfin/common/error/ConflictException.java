package com.shreenidhi.microfin.common.error;

import java.util.Map;
import org.springframework.http.HttpStatus;

/** Thrown on uniqueness, optimistic lock, or state-conflict errors. */
public class ConflictException extends ApiException {

    private final Map<String, Object> properties;

    public ConflictException(String detail) {
        this("CONFLICT", detail, Map.of());
    }

    public ConflictException(String code, String detail) {
        this(code, detail, Map.of());
    }

    public ConflictException(String code, String detail, Map<String, Object> properties) {
        super(HttpStatus.CONFLICT, code, detail);
        this.properties = properties == null ? Map.of() : Map.copyOf(properties);
    }

    @Override
    public Map<String, Object> getProperties() {
        return properties;
    }
}
