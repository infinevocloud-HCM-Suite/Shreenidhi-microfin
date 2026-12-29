package com.shreenidhi.microfin.ledger.penalty;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Command for replaying a legacy penalty waiver during data migration (T-45 rule 17). */
public record MigrationWaiverCommand(
    Long loanId,
    Long penaltyChargeId,
    BigDecimal amount,
    LocalDate waivedOn,
    String reason,
    Long approvedBy,
    String legacyId
) {
}
