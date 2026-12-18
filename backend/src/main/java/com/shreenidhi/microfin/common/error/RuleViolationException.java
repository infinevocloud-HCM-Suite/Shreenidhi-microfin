package com.shreenidhi.microfin.common.error;

import java.util.List;
import org.springframework.http.HttpStatus;

/** Thrown when a domain or business rule rejects a valid-syntax request. */
public class RuleViolationException extends ApiException {

    public RuleViolationException(String code, String detail) {
        super(HttpStatus.BAD_REQUEST, code, detail);
    }

    public RuleViolationException(String code, String detail, List<FieldValidationError> errors) {
        super(HttpStatus.BAD_REQUEST, code, detail, errors);
    }
}

