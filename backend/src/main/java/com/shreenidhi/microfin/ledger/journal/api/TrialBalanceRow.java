package com.shreenidhi.microfin.ledger.journal.api;

import com.shreenidhi.microfin.core.accounts.api.AccountType;
import java.math.BigDecimal;

/** One account's debit, credit, and net balance in a {@link TrialBalance}. */
public record TrialBalanceRow(
    String accountCode,
    String name,
    AccountType type,
    BigDecimal debit,
    BigDecimal credit,
    BigDecimal balance
) {
}
