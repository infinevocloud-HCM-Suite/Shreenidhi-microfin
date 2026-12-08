package com.shreenidhi.microfin.core.settings.api;

/** Lookup item DTO. */
public record LookupValueDto(
    Long id,
    String code,
    String label,
    int sortOrder,
    boolean active,
    Long version
) {
}
