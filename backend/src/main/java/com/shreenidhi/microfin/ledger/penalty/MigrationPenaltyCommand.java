package com.shreenidhi.microfin.ledger.penalty;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Command for replaying a legacy penalty charge during data migration (T-45 rule 17). */
public record MigrationPenaltyCommand(
    Long loanId,
    BigDecimal amount,
    LocalDate chargedOn,
    String periodKey,
    String reason,
    String legacyId
) {
}
