package com.shreenidhi.microfin.core.masters.api;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;
import java.util.Set;

/** Runs bean validation inside controller handlers after {@code @PreAuthorize} passes. */
final class RequestValidation {

    private RequestValidation() {
    }

    static <T> void validate(Validator validator, T payload) {
        Set<ConstraintViolation<T>> violations = validator.validate(payload);
        if (!violations.isEmpty()) {
            throw new ConstraintViolationException(violations);
        }
    }
}
