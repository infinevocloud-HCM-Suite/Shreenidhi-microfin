package com.shreenidhi.microfin.ledger.posting;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Migration replay command invoked by {@code tools/migration} (T-13 / T-14) through {@link PostingService#replay}. */
public record MigrationReceiptCommand(
    Long loanId,
    String requestId,
    BigDecimal amount,
    String mode,
    String reference,
    boolean emiOnly,
    LocalDate receiptDate,
    Long collectedBy,
    BigDecimal latitude,
    BigDecimal longitude,
    String migratedFrom
) {
}
