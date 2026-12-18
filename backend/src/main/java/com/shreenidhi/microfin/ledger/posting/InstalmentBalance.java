package com.shreenidhi.microfin.ledger.posting;

import com.shreenidhi.microfin.ledger.domain.InstallmentStatus;
import java.math.BigDecimal;
import java.time.LocalDate;

/** Open instalment snapshot used by {@link DuesCalculator}. */
public record InstalmentBalance(
    Long installmentId,
    int seqNo,
    LocalDate dueDate,
    BigDecimal principalDue,
    BigDecimal interestDue,
    BigDecimal amountDue,
    BigDecimal paidAmount,
    BigDecimal balance,
    InstallmentStatus status
) {
}
