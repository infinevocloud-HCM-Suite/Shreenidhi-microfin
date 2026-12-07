package com.shreenidhi.microfin.common.error;

import org.springframework.http.HttpStatus;

/** Base runtime exception mapped to RFC 9457 Problem Details with a stable error code. */
public abstract class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    protected ApiException(HttpStatus status, String code, String detail) {
        super(detail);
        this.status = status;
        this.code = code;
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getCode() {
        return code;
    }
}

