package com.shreenidhi.microfin.core.pipeline.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Request payload to reject an application at its current stage. */
public record RejectRequest(
    @NotBlank String expectedStage,
    @NotBlank @Size(max = 500) String reason
) {
}
