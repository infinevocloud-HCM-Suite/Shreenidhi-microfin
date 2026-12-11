package com.shreenidhi.microfin.ledger.journal;

import com.shreenidhi.microfin.core.accounts.api.AccountCode;
import com.shreenidhi.microfin.ledger.domain.Direction;
import java.math.BigDecimal;

/** Single debit or credit line inside a {@link JournalEntryRequest}. */
public record JournalLineRequest(
    AccountCode account,
    Direction direction,
    BigDecimal amount,
    Long agentUserId,
    String memo
) {
}
