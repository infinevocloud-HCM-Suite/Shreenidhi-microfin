package com.shreenidhi.microfin.core.settings.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Payload for adding a lookup value to an editable lookup type. */
public record CreateLookupValueRequest(
    @NotBlank @Size(max = 40) String code,
    @NotBlank @Size(max = 120) String label,
    Integer sortOrder
) {
}
