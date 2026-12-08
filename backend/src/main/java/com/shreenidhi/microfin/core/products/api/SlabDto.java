package com.shreenidhi.microfin.core.products.api;

import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;

/** Day-band row DTO inside {@link PenaltyRuleDto}. */
public record SlabDto(
    @NotNull Integer fromDay,
    Integer toDay,
    BigDecimal amountPerDay,
    BigDecimal flatAmount
) {
}
