package com.shreenidhi.microfin.common.error;

import org.springframework.http.HttpStatus;

/** Thrown when an authenticated caller lacks the required action or data scope. */
public class ForbiddenException extends ApiException {

    public ForbiddenException(String detail) {
        super(HttpStatus.FORBIDDEN, "FORBIDDEN", detail);
    }

    public ForbiddenException(String code, String detail) {
        super(HttpStatus.FORBIDDEN, code, detail);
    }
}

