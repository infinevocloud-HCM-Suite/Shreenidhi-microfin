package com.shreenidhi.microfin.core.products.api;

import com.shreenidhi.microfin.core.products.domain.InterestMethod;
import com.shreenidhi.microfin.core.products.domain.RateBasis;
import com.shreenidhi.microfin.core.products.domain.RepaymentFrequency;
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
    @Min(0) @Max(28) int graceDays,
    @Min(1) int overdueAfterDays,
    @Min(2) int npaAfterDays,
    @Min(0) int backdateLimitDays,
    @Min(1) int maxActiveLoansPerPerson,
    boolean skipSundays,
    boolean skipHolidays,
    boolean allowRateOverride,
    @NotNull LocalDate effectiveFrom,
    boolean isDefault,
    boolean active,
    Long version,
    @NotNull @Valid PenaltyRuleDto penalty,
    @Valid List<RangeDto> ranges,
    @Valid List<DocumentDto> documents
) {
}
