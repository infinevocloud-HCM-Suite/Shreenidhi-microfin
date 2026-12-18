package com.shreenidhi.microfin.core.settings.api;

import java.time.LocalDate;

/** Financial year DTO. */
public record FinancialYearDto(
    Long id,
    String code,
    LocalDate startDate,
    LocalDate endDate,
    boolean currentYear
) {
}
