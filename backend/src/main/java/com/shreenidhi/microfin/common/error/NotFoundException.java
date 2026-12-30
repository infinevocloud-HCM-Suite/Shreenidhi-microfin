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

    private NotFoundException(String code, String detail, boolean coded) {
        super(HttpStatus.NOT_FOUND, code, detail);
    }

    /** A 404 with a specific error code (e.g. {@code MEMBER_NOT_IN_CENTRE}) instead of the generic {@code NOT_FOUND}. */
    public static NotFoundException withCode(String code, String detail) {
        return new NotFoundException(code, detail, true);
    }
}

