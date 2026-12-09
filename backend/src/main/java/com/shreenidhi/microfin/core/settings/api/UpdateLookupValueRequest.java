package com.shreenidhi.microfin.core.settings.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Payload for updating a lookup value. */
public record UpdateLookupValueRequest(
    @NotBlank @Size(max = 120) String label,
    Integer sortOrder,
    @NotNull Boolean active,
    @NotNull Long version
) {
}
