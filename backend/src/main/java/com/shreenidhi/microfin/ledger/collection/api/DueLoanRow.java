package com.shreenidhi.microfin.ledger.collection.api;

import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import java.math.BigDecimal;
import java.time.LocalDate;

/** One row on the Collection Dues list (T-20 §6). */
public record DueLoanRow(
    Long loanId,
    String loanNumber,
    Long borrowerId,
    String borrowerName,
    String borrowerPhone,
    Long branchId,
    String branchName,
    LoanStatus loanStatus,
    Long agentUserId,
    String agentName,
    BigDecimal instalmentAmount,
    BigDecimal todayEmiDue,
    BigDecimal overdueEarlierDue,
    BigDecimal instalmentDue,
    BigDecimal instalmentOutstanding,
    BigDecimal penaltyDue,
    BigDecimal bounceDue,
    BigDecimal feeDue,
    BigDecimal chargesDue,
    BigDecimal totalDue,
    BigDecimal maxCollectible,
    int overdueInstalments,
    LocalDate nextDueDate,
    BigDecimal paidToday,
    DueLoanStatus collectionStatus,
    boolean pastTenure,
    LocalDate endDate
) {
}
