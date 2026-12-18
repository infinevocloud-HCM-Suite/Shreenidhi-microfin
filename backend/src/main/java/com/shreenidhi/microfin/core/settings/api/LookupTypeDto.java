package com.shreenidhi.microfin.core.settings.api;

import java.util.List;

/** Lookup category with its configured values. */
public record LookupTypeDto(
    Long id,
    String code,
    String name,
    boolean editable,
    List<LookupValueDto> values
) {
}
