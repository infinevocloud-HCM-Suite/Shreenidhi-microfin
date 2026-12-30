package com.shreenidhi.microfin.ledger.posting;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.ledger.domain.InterestMethod;
import com.shreenidhi.microfin.ledger.domain.PaymentMode;
import com.shreenidhi.microfin.ledger.domain.RateBasis;
import com.shreenidhi.microfin.ledger.domain.RepaymentFrequency;
import com.shreenidhi.microfin.ledger.schedule.CollectionCalendar;
import java.math.BigDecimal;
import java.time.LocalDate;

/** Command to initialize a disbursed loan account, write its schedule, and post disbursement/fee ledger entries. */
public record DisbursementCommand(
    LoanType loanType,
    Long applicationId,
    Long borrowerId,
    Long branchId,
    Long productId,
    BigDecimal principal,
    BigDecimal interestRate,
    RateBasis rateBasis,
    InterestMethod interestMethod,
    int tenureMonths,
    RepaymentFrequency repaymentFrequency,
    LocalDate disbursedOn,
    LocalDate firstDueDate,
    PaymentMode disbursementMode,
    boolean skipSundays,
    boolean skipHolidays,
    CollectionCalendar collectionCalendar,
    FeePosting fee
) {
    /** Compatibility constructor defaulting {@code firstDueDate} to {@code null} (T-35 business loans). */
    public DisbursementCommand(
        LoanType loanType,
        Long applicationId,
        Long borrowerId,
        Long branchId,
        Long productId,
        BigDecimal principal,
        BigDecimal interestRate,
        RateBasis rateBasis,
        InterestMethod interestMethod,
        int tenureMonths,
        RepaymentFrequency repaymentFrequency,
        LocalDate disbursedOn,
        PaymentMode disbursementMode,
        boolean skipSundays,
        boolean skipHolidays,
        CollectionCalendar collectionCalendar,
        FeePosting fee
    ) {
        this(loanType, applicationId, borrowerId, branchId, productId, principal, interestRate, rateBasis,
            interestMethod, tenureMonths, repaymentFrequency, disbursedOn, null, disbursementMode,
            skipSundays, skipHolidays, collectionCalendar, fee);
    }

    /** Optional paid processing fee to charge and settle atomically with disbursement. */
    public record FeePosting(
        BigDecimal feeAmount,
        BigDecimal gstAmount,
        BigDecimal otherFeeAmount,
        LocalDate receiptDate,
        String paymentMode,
        String paymentReference,
        Long collectedBy,
        Long recordedBy
    ) {
        /** Compatibility constructor defaulting {@code otherFeeAmount} to zero (T-35 business loans). */
        public FeePosting(
            BigDecimal feeAmount,
            BigDecimal gstAmount,
            LocalDate receiptDate,
            String paymentMode,
            String paymentReference,
            Long collectedBy,
            Long recordedBy
        ) {
            this(feeAmount, gstAmount, BigDecimal.ZERO, receiptDate, paymentMode, paymentReference,
                collectedBy, recordedBy);
        }
    }
}
