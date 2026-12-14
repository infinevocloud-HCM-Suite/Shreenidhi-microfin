package com.shreenidhi.microfin.ledger.posting;

import com.shreenidhi.microfin.ledger.domain.ChargeType;
import java.math.BigDecimal;
import java.time.LocalDate;

/** Open positive charge snapshot used by {@link DuesCalculator}. */
public record ChargeBalance(
    Long chargeId,
    ChargeType chargeType,
    LocalDate chargedOn,
    BigDecimal amount,
    BigDecimal paid,
    BigDecimal balance
) {
}
