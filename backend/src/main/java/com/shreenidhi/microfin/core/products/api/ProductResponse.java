package com.shreenidhi.microfin.core.products.api;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.core.products.domain.InterestMethod;
import com.shreenidhi.microfin.core.products.domain.RateBasis;
import com.shreenidhi.microfin.core.products.domain.RepaymentFrequency;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

/** Full administrative view of a loan product and its configuration children. */
public record ProductResponse(
    Long id,
    LoanType loanType,
    String code,
    String name,
    String description,
    BigDecimal interestRate,
    RateBasis rateBasis,
    InterestMethod interestMethod,
    Set<RepaymentFrequency> allowedFrequencies,
    BigDecimal minAmount,
    BigDecimal maxAmount,
    BigDecimal processingFeePercent,
    BigDecimal feeGstPercent,
    int graceDays,
    int overdueAfterDays,
    int npaAfterDays,
    int backdateLimitDays,
    int maxActiveLoansPerPerson,
    boolean skipSundays,
    boolean skipHolidays,
    boolean allowRateOverride,
    LocalDate effectiveFrom,
    boolean isDefault,
    boolean active,
    Long version,
    PenaltyRuleDto penalty,
    List<RangeDto> ranges,
    List<DocumentDto> documents,
    LocalDateTime updatedAt,
    String updatedByName
) {
}
