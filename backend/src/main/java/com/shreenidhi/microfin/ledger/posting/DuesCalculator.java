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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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

    /**
     * Plans a foreclosure settlement allocation clearing all charges and leaving each instalment with
     * {@code withheld_i} on interest (T-12 rule 21).
     */
    public static AllocationPlan planSettlement(Dues dues, BigDecimal amount, Map<Long, BigDecimal> withheld) {
        Objects.requireNonNull(dues, "dues must not be null");
        Objects.requireNonNull(amount, "amount must not be null");
        Objects.requireNonNull(withheld, "withheld must not be null");

        BigDecimal zero = Money.scale(BigDecimal.ZERO);
        BigDecimal remaining = Money.scale(amount);
        if (remaining.compareTo(zero) <= 0) {
            throw new IllegalArgumentException("Settlement amount must be positive");
        }

        BigDecimal totalWithheld = zero;
        for (BigDecimal w : withheld.values()) {
            BigDecimal scaledW = w == null ? zero : Money.scale(w);
            if (scaledW.compareTo(zero) < 0) {
                throw new IllegalArgumentException("Withheld rebate cannot be negative");
            }
            totalWithheld = Money.scale(totalWithheld.add(scaledW));
        }

        BigDecimal expectedAmount = Money.scale(dues.maxCollectible().subtract(totalWithheld));
        if (remaining.compareTo(expectedAmount) != 0) {
            throw new IllegalArgumentException(
                "Settlement amount " + remaining + " does not match maxCollectible - withheld ("
                    + expectedAmount + ")");
        }

        List<PlannedAllocation> allocations = new ArrayList<>();
        BigDecimal penaltyApplied = zero;
        BigDecimal feeApplied = zero;
        BigDecimal interestApplied = zero;
        BigDecimal principalApplied = zero;

        for (ChargeBalance charge : dues.charges()) {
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

        for (InstalmentBalance inst : dues.instalments()) {
            BigDecimal interestPaidBefore = inst.paidAmount().min(inst.interestDue());
            BigDecimal interestLeft = Money.scale(inst.interestDue().subtract(interestPaidBefore).max(zero));
            BigDecimal withheldInst = Money.scale(withheld.getOrDefault(inst.installmentId(), zero));
            if (withheldInst.compareTo(interestLeft) > 0) {
                throw new IllegalArgumentException(
                    "Withheld rebate " + withheldInst + " exceeds unpaid interest " + interestLeft
                        + " for instalment " + inst.installmentId());
            }

            BigDecimal interestCap = Money.scale(interestLeft.subtract(withheldInst));
            BigDecimal takeInterest = remaining.min(interestCap);
            if (takeInterest.compareTo(zero) > 0) {
                allocations.add(new PlannedAllocation(
                    TargetKind.INSTALMENT, inst.installmentId(), AllocationKind.INTEREST, takeInterest));
                interestApplied = interestApplied.add(takeInterest);
                remaining = remaining.subtract(takeInterest);
            }

            BigDecimal principalLeft = Money.scale(inst.balance().subtract(interestLeft).max(zero));
            BigDecimal takePrincipal = remaining.min(principalLeft);
            if (takePrincipal.compareTo(zero) > 0) {
                allocations.add(new PlannedAllocation(
                    TargetKind.INSTALMENT, inst.installmentId(), AllocationKind.PRINCIPAL, takePrincipal));
                principalApplied = principalApplied.add(takePrincipal);
                remaining = remaining.subtract(takePrincipal);
            }

            BigDecimal expectedLeft = withheldInst;
            BigDecimal actualLeft = Money.scale(inst.balance().subtract(takeInterest).subtract(takePrincipal));
            if (actualLeft.compareTo(expectedLeft) != 0) {
                throw new IllegalStateException(
                    "Instalment " + inst.installmentId() + " post-settlement balance " + actualLeft
                        + " does not equal withheld " + expectedLeft);
            }
        }

        if (remaining.compareTo(zero) != 0) {
            throw new IllegalStateException("Settlement allocation remainder " + remaining);
        }

        return new AllocationPlan(
            List.copyOf(allocations),
            Money.scale(penaltyApplied),
            Money.scale(feeApplied),
            Money.scale(interestApplied),
            Money.scale(principalApplied)
        );
    }

    /**
     * Projects post-posting dues from pre-posting {@link Dues} and an {@link AllocationPlan}
     * so receipt snapshots can be persisted before writing allocations or mutating instalments.
     */
    public static Dues projectAfter(Dues before, AllocationPlan plan, LocalDate asOf) {
        Objects.requireNonNull(before, "before must not be null");
        Objects.requireNonNull(plan, "plan must not be null");
        Objects.requireNonNull(asOf, "asOf must not be null");
        BigDecimal zero = Money.scale(BigDecimal.ZERO);

        Map<Long, BigDecimal> instAdded = new HashMap<>();
        Map<Long, BigDecimal> chargeAdded = new HashMap<>();
        for (PlannedAllocation planned : plan.allocations()) {
            if (planned.targetKind() == TargetKind.CHARGE) {
                chargeAdded.merge(planned.targetId(), planned.amount(), BigDecimal::add);
            } else {
                instAdded.merge(planned.targetId(), planned.amount(), BigDecimal::add);
            }
        }

        BigDecimal instalmentDue = zero;
        BigDecimal instalmentOutstanding = zero;
        List<InstalmentBalance> nextInstalments = new ArrayList<>();
        for (InstalmentBalance ib : before.instalments()) {
            BigDecimal added = Money.scale(instAdded.getOrDefault(ib.installmentId(), zero));
            BigDecimal nextBal = Money.scale(ib.balance().subtract(added));
            if (nextBal.compareTo(zero) > 0) {
                instalmentOutstanding = instalmentOutstanding.add(nextBal);
                if (!ib.dueDate().isAfter(asOf)) {
                    instalmentDue = instalmentDue.add(nextBal);
                }
                BigDecimal nextPaid = Money.scale(ib.paidAmount().add(added));
                InstallmentStatus nextStatus = added.compareTo(zero) > 0 && ib.status() != InstallmentStatus.OVERDUE
                    ? InstallmentStatus.PARTLY_PAID
                    : ib.status();
                nextInstalments.add(new InstalmentBalance(
                    ib.installmentId(),
                    ib.seqNo(),
                    ib.dueDate(),
                    ib.principalDue(),
                    ib.interestDue(),
                    ib.amountDue(),
                    nextPaid,
                    nextBal,
                    nextStatus
                ));
            }
        }

        BigDecimal chargesDue = zero;
        List<ChargeBalance> nextCharges = new ArrayList<>();
        for (ChargeBalance cb : before.charges()) {
            BigDecimal paidNow = Money.scale(chargeAdded.getOrDefault(cb.chargeId(), zero));
            BigDecimal nextBal = Money.scale(cb.balance().subtract(paidNow));
            if (nextBal.compareTo(zero) > 0) {
                chargesDue = chargesDue.add(nextBal);
                nextCharges.add(new ChargeBalance(
                    cb.chargeId(),
                    cb.chargeType(),
                    cb.chargedOn(),
                    cb.amount(),
                    Money.scale(cb.paid().add(paidNow)),
                    nextBal
                ));
            }
        }

        instalmentDue = Money.scale(instalmentDue);
        instalmentOutstanding = Money.scale(instalmentOutstanding);
        chargesDue = Money.scale(chargesDue);
        return new Dues(
            instalmentDue,
            instalmentOutstanding,
            chargesDue,
            Money.scale(instalmentDue.add(chargesDue)),
            Money.scale(instalmentOutstanding.add(chargesDue)),
            List.copyOf(nextInstalments),
            List.copyOf(nextCharges)
        );
    }
}
