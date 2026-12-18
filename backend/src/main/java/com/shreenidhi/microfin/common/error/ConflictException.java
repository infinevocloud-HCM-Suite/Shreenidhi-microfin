package com.shreenidhi.microfin.common.error;

import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;

/** Thrown on uniqueness, optimistic lock, or state-conflict errors. */
public class ConflictException extends ApiException {

    public ConflictException(String detail) {
        super(HttpStatus.CONFLICT, "CONFLICT", detail);
    }

    public ConflictException(String code, String detail) {
        super(HttpStatus.CONFLICT, code, detail);
    }

    public ConflictException(String code, String detail, Map<String, Object> properties) {
        super(HttpStatus.CONFLICT, code, detail, List.of(), properties);
    }
}

