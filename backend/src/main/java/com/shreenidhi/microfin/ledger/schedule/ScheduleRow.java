package com.shreenidhi.microfin.ledger.schedule;

import java.math.BigDecimal;
import java.time.LocalDate;

/** One generated instalment row with exact principal and interest split. */
public record ScheduleRow(
    int seqNo,
    LocalDate dueDate,
    BigDecimal principalDue,
    BigDecimal interestDue,
    BigDecimal amountDue
) {
}
