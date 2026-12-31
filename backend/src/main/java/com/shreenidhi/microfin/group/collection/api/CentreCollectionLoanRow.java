package com.shreenidhi.microfin.group.collection.api;

import com.shreenidhi.microfin.ledger.collection.api.DueLoanStatus;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import java.math.BigDecimal;
import java.time.LocalDate;

/** One member loan row on a centre's collection sheet (T-53). */
public record CentreCollectionLoanRow(
    Long loanId,
    String loanNumber,
    Long borrowerId,
    String borrowerName,
    String borrowerPhone,
    boolean leader,
    LoanStatus loanStatus,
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
    boolean pastTenure
) {
}
