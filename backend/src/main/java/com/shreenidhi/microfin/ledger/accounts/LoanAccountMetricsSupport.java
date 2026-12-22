package com.shreenidhi.microfin.ledger.accounts;

import com.shreenidhi.microfin.common.money.Money;
import com.shreenidhi.microfin.ledger.domain.ChargeType;
import com.shreenidhi.microfin.ledger.domain.LoanAccountBase;
import com.shreenidhi.microfin.ledger.domain.LoanChargeBase;
import com.shreenidhi.microfin.ledger.domain.LoanInstallmentBase;
import com.shreenidhi.microfin.ledger.posting.ChargeBalance;
import com.shreenidhi.microfin.ledger.posting.Dues;
import com.shreenidhi.microfin.ledger.posting.DuesCalculator;
import com.shreenidhi.microfin.ledger.posting.InstalmentBalance;
import com.shreenidhi.microfin.ledger.status.LoanStatusEvaluator;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** Pure live-figure calculations shared between {@link LoanAccountsQueryService} and {@link LoanStatementQueryService}. */
final class LoanAccountMetricsSupport {

    private LoanAccountMetricsSupport() {
    }

    static LiveMetrics compute(
        LoanAccountBase loan,
        List<? extends LoanInstallmentBase> openInstallments,
        List<ChargeBalance> openCharges,
        List<? extends LoanChargeBase> allCharges,
        Map<Long, BigDecimal> paidByCharge,
        BigDecimal totalCollected,
        LocalDate today
    ) {
        Dues dues = LoanStatusEvaluator.isOpen(loan.getStatus())
            ? DuesCalculator.compute(openInstallments, openCharges, today)
            : null;
        return computeFromDues(loan, dues, allCharges, paidByCharge, totalCollected, today);
    }

    static LiveMetrics computeFromDues(
        LoanAccountBase loan,
        Dues dues,
        List<? extends LoanChargeBase> allCharges,
        Map<Long, BigDecimal> paidByCharge,
        BigDecimal totalCollected,
        LocalDate today
    ) {
        BigDecimal zero = Money.scale(BigDecimal.ZERO);
        BigDecimal penaltyCharged = zero;
        BigDecimal penaltyPaid = zero;
        BigDecimal penaltyWaived = zero;
        BigDecimal bounceCharged = zero;
        BigDecimal bouncePaid = zero;
        BigDecimal feeCharged = zero;
        BigDecimal feePaid = zero;
        BigDecimal totalRebated = zero;
        BigDecimal totalWrittenOff = zero;

        for (LoanChargeBase charge : allCharges) {
            BigDecimal amount = Money.scale(charge.getAmount());
            BigDecimal absAmount = Money.scale(amount.abs());
            BigDecimal paid = Money.scale(paidByCharge.getOrDefault(charge.getId(), zero));
            switch (charge.getChargeType()) {
                case PENALTY -> {
                    if (amount.compareTo(zero) > 0) {
                        penaltyCharged = penaltyCharged.add(amount);
                        penaltyPaid = penaltyPaid.add(paid);
                    }
                }
                case BOUNCE -> {
                    if (amount.compareTo(zero) > 0) {
                        bounceCharged = bounceCharged.add(amount);
                        bouncePaid = bouncePaid.add(paid);
                    }
                }
                case PROCESSING_FEE, OTHER_FEE -> {
                    if (amount.compareTo(zero) > 0) {
                        feeCharged = feeCharged.add(amount);
                        feePaid = feePaid.add(paid);
                    }
                }
                case WAIVER -> penaltyWaived = penaltyWaived.add(absAmount);
                case REBATE -> totalRebated = totalRebated.add(absAmount);
                case WRITE_OFF -> totalWrittenOff = totalWrittenOff.add(absAmount);
            }
        }

        if (!LoanStatusEvaluator.isOpen(loan.getStatus()) || dues == null) {
            return new LiveMetrics(
                zero, zero, zero, zero,
                zero, zero, zero, zero, zero,
                Money.scale(penaltyCharged), Money.scale(penaltyPaid), Money.scale(penaltyWaived),
                Money.scale(bounceCharged), Money.scale(bouncePaid),
                Money.scale(feeCharged), Money.scale(feePaid),
                Money.scale(totalCollected), Money.scale(totalRebated), Money.scale(totalWrittenOff),
                0, false);
        }

        return fromDues(loan, dues,
            Money.scale(penaltyCharged), Money.scale(penaltyPaid), Money.scale(penaltyWaived),
            Money.scale(bounceCharged), Money.scale(bouncePaid),
            Money.scale(feeCharged), Money.scale(feePaid),
            Money.scale(totalCollected), Money.scale(totalRebated), Money.scale(totalWrittenOff),
            today);
    }

    private static LiveMetrics fromDues(
        LoanAccountBase loan,
        Dues dues,
        BigDecimal penaltyCharged,
        BigDecimal penaltyPaid,
        BigDecimal penaltyWaived,
        BigDecimal bounceCharged,
        BigDecimal bouncePaid,
        BigDecimal feeCharged,
        BigDecimal feePaid,
        BigDecimal totalCollected,
        BigDecimal totalRebated,
        BigDecimal totalWrittenOff,
        LocalDate today
    ) {
        BigDecimal zero = Money.scale(BigDecimal.ZERO);
        BigDecimal overdue = zero;
        BigDecimal notYetDue = zero;
        BigDecimal dueToday = zero;
        for (InstalmentBalance ib : dues.instalments()) {
            if (ib.dueDate().isBefore(today)) {
                overdue = overdue.add(ib.balance());
            } else {
                notYetDue = notYetDue.add(ib.balance());
                if (ib.dueDate().isEqual(today)) {
                    dueToday = dueToday.add(ib.balance());
                }
            }
        }

        BigDecimal penaltyOut = zero;
        BigDecimal bounceOut = zero;
        BigDecimal feeOut = zero;
        for (ChargeBalance cb : dues.charges()) {
            if (cb.chargeType() == ChargeType.PENALTY) {
                penaltyOut = penaltyOut.add(cb.balance());
            } else if (cb.chargeType() == ChargeType.BOUNCE) {
                bounceOut = bounceOut.add(cb.balance());
            } else if (cb.chargeType() == ChargeType.PROCESSING_FEE || cb.chargeType() == ChargeType.OTHER_FEE) {
                feeOut = feeOut.add(cb.balance());
            }
        }

        int dpd = LoanStatusEvaluator.dpd(dues.instalments(), today);
        boolean pastTenure = today.isAfter(loan.getEndDate());

        return new LiveMetrics(
            Money.scale(dues.instalmentOutstanding()),
            Money.scale(overdue),
            Money.scale(notYetDue),
            Money.scale(dueToday),
            Money.scale(penaltyOut),
            Money.scale(bounceOut),
            Money.scale(feeOut),
            Money.scale(dues.chargesDue()),
            Money.scale(dues.maxCollectible()),
            Money.scale(penaltyCharged),
            Money.scale(penaltyPaid),
            Money.scale(penaltyWaived),
            Money.scale(bounceCharged),
            Money.scale(bouncePaid),
            Money.scale(feeCharged),
            Money.scale(feePaid),
            Money.scale(totalCollected),
            Money.scale(totalRebated),
            Money.scale(totalWrittenOff),
            dpd,
            pastTenure);
    }

    record LiveMetrics(
        BigDecimal instalmentOutstanding,
        BigDecimal overdueAmount,
        BigDecimal notYetDueAmount,
        BigDecimal dueTodayAmount,
        BigDecimal penaltyOutstanding,
        BigDecimal bounceOutstanding,
        BigDecimal feeOutstanding,
        BigDecimal chargesOutstanding,
        BigDecimal totalOutstanding,
        BigDecimal penaltyCharged,
        BigDecimal penaltyPaid,
        BigDecimal penaltyWaived,
        BigDecimal bounceCharged,
        BigDecimal bouncePaid,
        BigDecimal feeCharged,
        BigDecimal feePaid,
        BigDecimal totalCollected,
        BigDecimal totalRebated,
        BigDecimal totalWrittenOff,
        int dpd,
        boolean pastTenure
    ) {
    }
}
