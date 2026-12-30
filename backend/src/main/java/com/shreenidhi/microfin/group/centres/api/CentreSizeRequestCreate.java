package com.shreenidhi.microfin.group.centres.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Request body to request an increase in a centre's maximum member capacity. */
public record CentreSizeRequestCreate(
    @NotNull Integer requestedSize,
    @NotBlank @Size(min = 5, max = 2000) String reason
) {
}
