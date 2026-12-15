package com.shreenidhi.microfin.ledger.penalty;

import com.shreenidhi.microfin.ledger.domain.ChargeType;
import java.math.BigDecimal;

/** Pure existing charge fields read by {@link PenaltyPlanner}. */
public record ChargeSnapshot(
    Long id,
    ChargeType chargeType,
    Long installmentId,
    String periodKey,
    BigDecimal amount,
    Long reversesChargeId
) {
}
