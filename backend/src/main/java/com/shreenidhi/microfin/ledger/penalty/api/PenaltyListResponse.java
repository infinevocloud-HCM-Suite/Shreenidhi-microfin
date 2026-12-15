package com.shreenidhi.microfin.ledger.penalty.api;

import com.shreenidhi.microfin.core.products.api.PenaltyRuleType;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/** Response for {@code GET /api/loans/{loanId}/penalties}. */
public record PenaltyListResponse(
    Long loanId,
    String loanNumber,
    String borrowerName,
    LoanStatus loanStatus,
    String productName,
    PenaltyFilter filter,
    Map<PenaltyFilter, Long> counts,
    BigDecimal unpaidTotal,
    BigDecimal totalCharged,
    BigDecimal totalPaid,
    BigDecimal totalWaived,
    boolean canWaive,
    BigDecimal waiveLimit,
    PenaltyRuleType ruleType,
    List<PenaltyRow> items
) {
}
