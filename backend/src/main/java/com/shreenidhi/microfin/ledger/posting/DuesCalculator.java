package com.shreenidhi.microfin.ledger.posting;

import com.shreenidhi.microfin.common.money.Money;
import com.shreenidhi.microfin.ledger.domain.AllocationKind;
import com.shreenidhi.microfin.ledger.domain.ChargeType;
import com.shreenidhi.microfin.ledger.domain.InstallmentStatus;
import com.shreenidhi.microfin.ledger.domain.LoanInstallmentBase;
import com.shreenidhi.microfin.ledger.posting.PlannedAllocation.TargetKind;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Pure dues computation and receipt allocation planner shared by preview ({@code GET /dues})
 * and posting ({@code POST /receipts}). Spec T-08 rules 10–18.
 */
public final class DuesCalculator {

    private DuesCalculator() {
    }

    public static Dues compute(
        List<? extends LoanInstallmentBase> openInstallments,
        List<ChargeBalance> openCharges,
        LocalDate asOf
    ) {
        Objects.requireNonNull(asOf, "asOf must not be null");
        BigDecimal zero = Money.scale(BigDecimal.ZERO);

        List<InstalmentBalance> instalments = (openInstallments == null ? List.<LoanInstallmentBase>of() : openInstallments)
            .stream()
            .filter(i -> i.getStatus() != InstallmentStatus.PAID)
            .map(i -> {
                BigDecimal amountDue = Money.scale(i.getAmountDue());
                BigDecimal paidAmount = Money.scale(i.getPaidAmount());
                BigDecimal balance = Money.scale(amountDue.subtract(paidAmount));
                return new InstalmentBalance(
                    i.getId(),
                    i.getSeqNo(),
                    i.getDueDate(),
                    Money.scale(i.getPrincipalDue()),
                    Money.scale(i.getInterestDue()),
                    amountDue,
                    paidAmount,
                    balance,
                    i.getStatus()
                );
            })
            .filter(ib -> ib.balance().compareTo(zero) > 0)
            .sorted(Comparator.comparingInt(InstalmentBalance::seqNo))
            .toList();

        BigDecimal instalmentDue = zero;
        BigDecimal instalmentOutstanding = zero;
        for (InstalmentBalance ib : instalments) {
            instalmentOutstanding = instalmentOutstanding.add(ib.balance());
            if (!ib.dueDate().isAfter(asOf)) {
                instalmentDue = instalmentDue.add(ib.balance());
            }
        }

        List<ChargeBalance> charges = (openCharges == null ? List.<ChargeBalance>of() : openCharges)
            .stream()
            .filter(c -> c.balance() != null && c.balance().compareTo(zero) > 0)
            .sorted(Comparator.comparing(ChargeBalance::chargedOn).thenComparing(ChargeBalance::chargeId))
            .toList();

        BigDecimal chargesDue = zero;
        for (ChargeBalance cb : charges) {
            chargesDue = chargesDue.add(Money.scale(cb.balance()));
        }

        instalmentDue = Money.scale(instalmentDue);
        instalmentOutstanding = Money.scale(instalmentOutstanding);
        chargesDue = Money.scale(chargesDue);
        BigDecimal totalDue = Money.scale(instalmentDue.add(chargesDue));
        BigDecimal maxCollectible = Money.scale(instalmentOutstanding.add(chargesDue));

        return new Dues(
            instalmentDue,
            instalmentOutstanding,
            chargesDue,
            totalDue,
            maxCollectible,
            instalments,
            charges
        );
    }

    public static AllocationPlan plan(Dues dues, BigDecimal amount, boolean emiOnly) {
        Objects.requireNonNull(dues, "dues must not be null");
        Objects.requireNonNull(amount, "amount must not be null");
        BigDecimal zero = Money.scale(BigDecimal.ZERO);
        BigDecimal remaining = Money.scale(amount);
        if (remaining.compareTo(zero) <= 0) {
            throw new IllegalArgumentException("Receipt amount must be positive");
        }
        BigDecimal cap = emiOnly ? dues.instalmentOutstanding() : dues.maxCollectible();
        if (remaining.compareTo(cap) > 0) {
            throw new IllegalArgumentException("Receipt amount " + remaining + " exceeds cap " + cap);
        }

        List<PlannedAllocation> allocations = new ArrayList<>();
        BigDecimal penaltyApplied = zero;
        BigDecimal feeApplied = zero;
        BigDecimal interestApplied = zero;
        BigDecimal principalApplied = zero;

        if (!emiOnly) {
            for (ChargeBalance charge : dues.charges()) {
                if (remaining.compareTo(zero) <= 0) {
                    break;
                }
                BigDecimal take = remaining.min(Money.scale(charge.balance()));
                if (take.compareTo(zero) > 0) {
                    AllocationKind kind = (charge.chargeType() == ChargeType.PENALTY
                        || charge.chargeType() == ChargeType.BOUNCE)
                        ? AllocationKind.PENALTY
                        : AllocationKind.FEE;
                    allocations.add(new PlannedAllocation(TargetKind.CHARGE, charge.chargeId(), kind, take));
                    if (kind == AllocationKind.PENALTY) {
                        penaltyApplied = penaltyApplied.add(take);
                    } else {
                        feeApplied = feeApplied.add(take);
                    }
                    remaining = remaining.subtract(take);
                }
            }
        }

        for (InstalmentBalance inst : dues.instalments()) {
            if (remaining.compareTo(zero) <= 0) {
                break;
            }
            BigDecimal interestPaidBefore = inst.paidAmount().min(inst.interestDue());
            BigDecimal interestLeft = Money.scale(inst.interestDue().subtract(interestPaidBefore).max(zero));
            BigDecimal takeInterest = remaining.min(interestLeft);
            if (takeInterest.compareTo(zero) > 0) {
                allocations.add(new PlannedAllocation(
                    TargetKind.INSTALMENT, inst.installmentId(), AllocationKind.INTEREST, takeInterest));
                interestApplied = interestApplied.add(takeInterest);
                remaining = remaining.subtract(takeInterest);
            }

            BigDecimal principalLeft = Money.scale(inst.balance().subtract(takeInterest));
            BigDecimal takePrincipal = remaining.min(principalLeft);
            if (takePrincipal.compareTo(zero) > 0) {
                allocations.add(new PlannedAllocation(
                    TargetKind.INSTALMENT, inst.installmentId(), AllocationKind.PRINCIPAL, takePrincipal));
                principalApplied = principalApplied.add(takePrincipal);
                remaining = remaining.subtract(takePrincipal);
            }
        }

        return new AllocationPlan(
            List.copyOf(allocations),
            Money.scale(penaltyApplied),
            Money.scale(feeApplied),
            Money.scale(interestApplied),
            Money.scale(principalApplied)
        );
    }
}
