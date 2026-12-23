package com.shreenidhi.microfin.ledger.accounts.api;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.ledger.domain.AllocationKind;
import com.shreenidhi.microfin.ledger.domain.ChargeType;
import com.shreenidhi.microfin.ledger.domain.InstallmentStatus;
import com.shreenidhi.microfin.ledger.domain.InterestMethod;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.domain.RateBasis;
import com.shreenidhi.microfin.ledger.domain.RepaymentFrequency;
import com.shreenidhi.microfin.ledger.posting.api.ReceiptResponse;
import com.shreenidhi.microfin.ledger.posting.api.ReceiptSummary;
import com.shreenidhi.microfin.ledger.status.api.StatusHistoryRow;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** Full loan statement payload returned by {@code GET /api/loans/{loanId}/statement}. */
public record LoanStatementResponse(
    Summary summary,
    List<ScheduleRow> schedule,
    List<StatementReceiptItem> receipts,
    List<ChargeRow> charges,
    List<StatusHistoryRow> statusHistory
) {

    /** Account terms and live ledger summary metrics (T-21 rules 5 and 7.1). */
    public record Summary(
        Long loanId,
        String loanNumber,
        LoanType loanType,
        Long branchId,
        String branchName,
        Long productId,
        String productName,
        Long borrowerId,
        String borrowerNumber,
        String borrowerName,
        String borrowerPhone,
        Long agentUserId,
        String agentName,
        LoanStatus status,
        LocalDateTime statusChangedAt,
        LocalDate disbursedOn,
        LocalDate startDate,
        LocalDate endDate,
        LocalDate closedOn,
        int tenureMonths,
        RepaymentFrequency repaymentFrequency,
        BigDecimal interestRate,
        RateBasis rateBasis,
        InterestMethod interestMethod,
        BigDecimal instalmentAmount,
        int instalmentCount,
        int dpd,
        boolean pastTenure,
        BigDecimal principal,
        BigDecimal totalInterest,
        BigDecimal totalReceivable,
        BigDecimal instalmentPaid,
        BigDecimal instalmentOutstanding,
        BigDecimal overdueAmount,
        BigDecimal notYetDueAmount,
        BigDecimal dueTodayAmount,
        BigDecimal penaltyCharged,
        BigDecimal penaltyPaid,
        BigDecimal penaltyWaived,
        BigDecimal penaltyOutstanding,
        BigDecimal bounceCharged,
        BigDecimal bouncePaid,
        BigDecimal bounceOutstanding,
        BigDecimal feeCharged,
        BigDecimal feePaid,
        BigDecimal feeOutstanding,
        BigDecimal chargesOutstanding,
        BigDecimal totalCollected,
        BigDecimal totalRebated,
        BigDecimal totalWrittenOff,
        BigDecimal totalOutstanding
    ) {
    }

    /** Per-instalment schedule row with its allocations and linked charges (rule 7.2). */
    public record ScheduleRow(
        Long installmentId,
        int seqNo,
        LocalDate dueDate,
        BigDecimal principalDue,
        BigDecimal interestDue,
        BigDecimal amountDue,
        BigDecimal paidAmount,
        BigDecimal balance,
        InstallmentStatus status,
        String derivedStatus,
        LocalDate paidOn,
        List<ScheduleAllocation> allocations,
        List<ChargeRow> charges
    ) {
    }

    /** Single allocation entry nested under an instalment or charge row (rule 7.2). */
    public record ScheduleAllocation(
        Long receiptId,
        String receiptNumber,
        LocalDate receiptDate,
        AllocationKind kind,
        BigDecimal amount,
        boolean receiptReversed
    ) {
    }

    /** Charge / waiver / rebate / write-off row with live balance and allocations (rule 7.4). */
    public record ChargeRow(
        Long chargeId,
        ChargeType chargeType,
        LocalDate chargedOn,
        Long installmentId,
        Integer installmentSeqNo,
        String periodKey,
        BigDecimal amount,
        BigDecimal paidAmount,
        BigDecimal balance,
        String derivedStatus,
        String reason,
        String approvedByName,
        Long reversesChargeId,
        List<ScheduleAllocation> allocations
    ) {
    }

    /** Receipt entry in statement receipts tab (rule 7.3). */
    public record StatementReceiptItem(
        ReceiptSummary receipt,
        BigDecimal outstandingAfter,
        String reversesReceiptNumber,
        String reversedByReceiptNumber,
        String reversalReason,
        ReceiptResponse.ForeclosureInfo settlement,
        List<ReceiptResponse.AllocationItem> allocations
    ) {
    }
}
