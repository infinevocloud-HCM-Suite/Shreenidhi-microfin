package com.shreenidhi.microfin.common.error;

import org.springframework.http.HttpStatus;

/** Thrown when a domain or business rule rejects a valid-syntax request. */
public class RuleViolationException extends ApiException {

    public RuleViolationException(String code, String detail) {
        super(HttpStatus.BAD_REQUEST, code, detail);
    }
}

