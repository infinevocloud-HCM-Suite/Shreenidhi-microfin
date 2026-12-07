package com.shreenidhi.microfin.common.error;

import org.springframework.http.HttpStatus;

/** Thrown when a requested entity does not exist or falls outside the caller's scope. */
public class NotFoundException extends ApiException {

    public NotFoundException(String entity, Object id) {
        super(HttpStatus.NOT_FOUND, "NOT_FOUND", "%s not found: %s".formatted(entity, id));
    }

    public NotFoundException(String detail) {
        super(HttpStatus.NOT_FOUND, "NOT_FOUND", detail);
    }
}

