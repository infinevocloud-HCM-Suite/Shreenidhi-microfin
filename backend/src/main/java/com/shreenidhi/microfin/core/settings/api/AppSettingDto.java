package com.shreenidhi.microfin.core.settings.api;

import com.shreenidhi.microfin.core.settings.domain.ValueType;

/** Global typed application setting DTO. */
public record AppSettingDto(
    String key,
    String value,
    ValueType valueType,
    boolean nullable,
    String description,
    Long version
) {
}
