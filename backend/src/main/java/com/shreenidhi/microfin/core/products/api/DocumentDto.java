package com.shreenidhi.microfin.core.products.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** Product document checklist item DTO. */
public record DocumentDto(
    @NotBlank String stageCode,
    @NotBlank String documentType,
    @NotNull DocumentAppliesTo appliesTo,
    Boolean mandatory
) {
}
