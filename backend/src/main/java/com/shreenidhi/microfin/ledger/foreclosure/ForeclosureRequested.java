package com.shreenidhi.microfin.ledger.foreclosure;

import com.shreenidhi.microfin.common.LoanType;
import java.math.BigDecimal;
import java.time.LocalDate;

/** Domain event published inside the request transaction when a foreclosure is asked (T-12 §6). */
public record ForeclosureRequested(
    LoanType loanType,
    Long foreclosureId,
    Long loanId,
    Long requestedBy,
    LocalDate quoteDate,
    BigDecimal rebateAmount,
    BigDecimal settlementAmount,
    String remarks
) {
}
