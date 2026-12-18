package com.shreenidhi.microfin.common.error;

/** Domain validation rule violation converted by callers into field validation errors. */
public record RuleViolation(String field, String code, String detail) {
}
