package com.shreenidhi.microfin.ledger.foreclosure.api;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

/** Checker approval payload with optional lower rebate override (T-12 rules 13–15). */
public record ForeclosureApproveDto(
    @NotNull BigDecimal expectedSettlement,
    BigDecimal rebateAmount,
    @Size(max = 500) String overrideReason,
    @Size(max = 500) String note
) {
}
