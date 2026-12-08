package com.shreenidhi.microfin.core.products.api;

import com.shreenidhi.microfin.core.products.domain.RateBasis;
import com.shreenidhi.microfin.core.products.domain.RepaymentFrequency;
import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

/** Offered product projection returned to application forms. */
public record OfferedProduct(
    Long id,
    String code,
    String name,
    BigDecimal interestRate,
    RateBasis rateBasis,
    Set<RepaymentFrequency> allowedFrequencies,
    BigDecimal minAmount,
    BigDecimal maxAmount,
    BigDecimal processingFeePercent,
    BigDecimal feeGstPercent,
    boolean allowRateOverride,
    boolean isDefault,
    List<RangeDto> ranges
) {
}
