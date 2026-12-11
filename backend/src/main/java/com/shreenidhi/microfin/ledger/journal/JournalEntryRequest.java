package com.shreenidhi.microfin.ledger.journal;

import com.shreenidhi.microfin.ledger.domain.JournalEntryType;
import java.time.LocalDate;
import java.util.List;

/** Command to post one balanced double-entry journal entry. */
public record JournalEntryRequest(
    JournalEntryType entryType,
    LocalDate entryDate,
    Long loanId,
    String sourceTable,
    Long sourceId,
    String description,
    String requestId,
    Long reversalOfEntryId,
    List<JournalLineRequest> lines
) {
}
