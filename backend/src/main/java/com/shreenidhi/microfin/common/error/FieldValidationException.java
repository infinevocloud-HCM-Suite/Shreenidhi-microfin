package com.shreenidhi.microfin.common.error;

import java.util.List;
import org.springframework.http.HttpStatus;

/** Thrown when service-level rules report field-scoped validation failures (400 VALIDATION_FAILED). */
public class FieldValidationException extends ApiException {

    private final List<FieldValidationError> errors;

    public FieldValidationException(List<FieldValidationError> errors) {
        super(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Validation failed");
        this.errors = errors == null ? List.of() : List.copyOf(errors);
    }

    public List<FieldValidationError> getErrors() {
        return errors;
    }
}
