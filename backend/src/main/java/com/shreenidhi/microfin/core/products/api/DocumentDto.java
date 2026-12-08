package com.shreenidhi.microfin.core.products.api;

import com.shreenidhi.microfin.core.products.domain.DocumentAppliesTo;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** Product document checklist item DTO. */
public record DocumentDto(
    @NotBlank String stageCode,
    @NotBlank String documentType,
    @NotNull DocumentAppliesTo appliesTo,
    boolean mandatory
) {
}
