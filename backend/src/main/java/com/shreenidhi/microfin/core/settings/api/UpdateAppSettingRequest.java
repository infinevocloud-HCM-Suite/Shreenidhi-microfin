package com.shreenidhi.microfin.core.settings.api;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Payload for updating a seeded {@code app_setting} value. */
public record UpdateAppSettingRequest(
    @Size(max = 500) String value,
    @NotNull Long version
) {
}
