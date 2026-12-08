package com.shreenidhi.microfin.core.products.api;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.util.List;

/** Amount band and allowed tenures DTO on a loan product. */
public record RangeDto(
    @NotNull BigDecimal minAmount,
    @NotNull BigDecimal maxAmount,
    @NotEmpty List<Integer> tenuresMonths
) {
}
