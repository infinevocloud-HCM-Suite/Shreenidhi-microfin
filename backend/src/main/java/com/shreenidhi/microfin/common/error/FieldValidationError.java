package com.shreenidhi.microfin.common.error;

/** Structured validation error item included under {@code errors} in problem-detail responses. */
public record FieldValidationError(String field, String code, String message) {
}

