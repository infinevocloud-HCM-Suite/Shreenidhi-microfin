package com.shreenidhi.microfin.core.pipeline.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Request payload to send an application back to an earlier stage. */
public record SendBackRequest(
    @NotBlank String expectedStage,
    @NotBlank String toStage,
    @NotBlank @Size(max = 500) String reason
) {
}
