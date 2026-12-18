package com.shreenidhi.microfin.core.products.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

/** Create/update payload for loan products; loanType and acting user come from security context. */
public record ProductRequest(
    @NotBlank @Size(max = 30) String code,
    @NotBlank @Size(max = 100) String name,
    @Size(max = 500) String description,
    @NotNull BigDecimal interestRate,
    @NotNull RateBasis rateBasis,
    InterestMethod interestMethod,
    @NotEmpty Set<RepaymentFrequency> allowedFrequencies,
    @NotNull BigDecimal minAmount,
    @NotNull BigDecimal maxAmount,
    @NotNull BigDecimal processingFeePercent,
    BigDecimal feeGstPercent,
    @NotNull @Min(0) @Max(28) Integer graceDays,
    @NotNull @Min(1) Integer overdueAfterDays,
    @NotNull @Min(2) Integer npaAfterDays,
    @NotNull @Min(0) Integer backdateLimitDays,
    @NotNull @Min(1) Integer maxActiveLoansPerPerson,
    @NotNull Boolean skipSundays,
    @NotNull Boolean skipHolidays,
    @NotNull Boolean allowRateOverride,
    @NotNull LocalDate effectiveFrom,
    @NotNull Boolean isDefault,
    @NotNull Boolean active,
    Long version,
    @NotNull @Valid PenaltyRuleDto penalty,
    @Valid List<RangeDto> ranges,
    @Valid List<DocumentDto> documents
) {
}
