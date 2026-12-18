package com.shreenidhi.microfin.core.settings.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.time.LocalDate;

/** Payload for creating a financial year. */
public record CreateFinancialYearRequest(
    @NotBlank @Pattern(regexp = "^\\d{2}-\\d{2}$") String code,
    @NotNull LocalDate startDate,
    @NotNull LocalDate endDate
) {
}
