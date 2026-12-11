package com.shreenidhi.microfin.ledger.journal.api;

import com.shreenidhi.microfin.common.LoanType;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** Double-entry trial balance as of a date for one loan schema or both combined ({@code loanType == null}). */
public record TrialBalance(
    LocalDate asOf,
    LoanType loanType,
    List<TrialBalanceRow> rows,
    BigDecimal totalDebit,
    BigDecimal totalCredit
) {
}
