package com.shreenidhi.microfin.ledger.foreclosure;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Command for replaying a legacy foreclosure during data migration (T-12 §5, §8, T-13/T-14). */
public record ForeclosureReplayCommand(
    Long loanId,
    LocalDate settlementDate,
    BigDecimal settlementAmount,
    BigDecimal rebateAmount,
    String mode,
    String reference,
    String remarks,
    Long approvedByUserId,
    String legacyId
) {
}
