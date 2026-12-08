package com.shreenidhi.microfin.core.products.api;

import com.shreenidhi.microfin.core.products.domain.PenaltyRuleType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.util.List;

/** Penalty configuration DTO attached to a loan product. */
public record PenaltyRuleDto(
    @NotNull PenaltyRuleType ruleType,
    BigDecimal amount,
    @NotNull @Min(0) @Max(28) Integer graceDays,
    BigDecimal capAmount,
    BigDecimal capPercentOfEmi,
    boolean stopAtEndDate,
    @Valid List<SlabDto> slabs
) {
}
