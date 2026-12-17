package com.shreenidhi.microfin.ledger.status.api;

import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import java.time.LocalDateTime;

/** One status transition row in {@link StatusPanelResponse}. */
public record StatusHistoryRow(
    LoanStatus fromStatus,
    LoanStatus toStatus,
    LocalDateTime changedAt,
    String changedByName,
    String reason
) {
}
