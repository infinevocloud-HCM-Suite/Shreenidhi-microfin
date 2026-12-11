package com.shreenidhi.microfin.ledger.posting;

import com.shreenidhi.microfin.ledger.domain.AllocationKind;
import java.math.BigDecimal;

/** One planned allocation line targeting either a charge or an instalment. */
public record PlannedAllocation(
    TargetKind targetKind,
    Long targetId,
    AllocationKind kind,
    BigDecimal amount
) {

    public enum TargetKind {
        INSTALMENT,
        CHARGE
    }
}
