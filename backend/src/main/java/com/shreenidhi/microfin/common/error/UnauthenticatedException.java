package com.shreenidhi.microfin.common.error;

import org.springframework.http.HttpStatus;

/** Thrown when no authenticated principal is available for a protected operation. */
public class UnauthenticatedException extends ApiException {

    public UnauthenticatedException(String detail) {
        super(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", detail);
    }

    public UnauthenticatedException(String code, String detail) {
        super(HttpStatus.UNAUTHORIZED, code, detail);
    }
}

