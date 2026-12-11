package com.shreenidhi.microfin.ledger.posting;

import com.shreenidhi.microfin.common.money.Money;
import java.math.BigDecimal;
import java.util.List;

/** Complete split of a receipt amount across charges and instalments. */
public record AllocationPlan(
    List<PlannedAllocation> allocations,
    BigDecimal penaltyApplied,
    BigDecimal feeApplied,
    BigDecimal interestApplied,
    BigDecimal principalApplied
) {

    public BigDecimal total() {
        return Money.scale(penaltyApplied.add(feeApplied).add(interestApplied).add(principalApplied));
    }
}
