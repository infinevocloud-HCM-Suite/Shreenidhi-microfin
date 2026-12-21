package com.shreenidhi.microfin.ledger.foreclosure;

import com.shreenidhi.microfin.common.money.Money;
import com.shreenidhi.microfin.ledger.posting.Dues;
import com.shreenidhi.microfin.ledger.posting.InstalmentBalance;
import com.shreenidhi.microfin.ledger.status.WriteOffCalculator;
import com.shreenidhi.microfin.ledger.status.WriteOffCalculator.WriteOffSplit;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Pure foreclosure calculator computing unearned interest, rebate cap, and withheld split (T-12 rules 5–9). */
public final class ForeclosureCalculator {

    private static final BigDecimal HUNDRED = new BigDecimal("100");

    private ForeclosureCalculator() {
    }

    /**
     * Computes foreclosure figures as of {@code d}. {@code allInstalments} should contain all loan instalments
     * (including paid ones) so the running period's start date can always be resolved from {@code seqNo - 1}.
     */
    public static ForeclosureFigures compute(
        Dues dues,
        List<InstalmentBalance> allInstalments,
        LocalDate disbursedOn,
        LocalDate d,
        BigDecimal capPercent,
        BigDecimal rebateOrNull
    ) {
        Objects.requireNonNull(dues, "dues must not be null");
        Objects.requireNonNull(allInstalments, "allInstalments must not be null");
        Objects.requireNonNull(disbursedOn, "disbursedOn must not be null");
        Objects.requireNonNull(d, "quote date d must not be null");
        Objects.requireNonNull(capPercent, "capPercent must not be null");

        BigDecimal zero = Money.scale(BigDecimal.ZERO);
        if (capPercent.compareTo(zero) < 0 || capPercent.compareTo(HUNDRED) > 0) {
            throw new IllegalArgumentException("Rebate cap percent must be between 0 and 100");
        }

        WriteOffSplit split = WriteOffCalculator.split(dues);
        BigDecimal principalOutstanding = split.principal();
        BigDecimal interestUnpaid = split.interest();
        BigDecimal penaltyOutstanding = split.penalty();
        BigDecimal feeOutstanding = split.fee();
        BigDecimal totalOutstanding = split.total();

        Map<Integer, LocalDate> dueBySeq = new HashMap<>();
        for (InstalmentBalance inst : allInstalments) {
            dueBySeq.put(inst.seqNo(), inst.dueDate());
        }
        for (InstalmentBalance inst : dues.instalments()) {
            dueBySeq.putIfAbsent(inst.seqNo(), inst.dueDate());
        }

        Integer runningSeqNo = dues.instalments().stream()
            .filter(i -> i.dueDate().isAfter(d))
            .map(InstalmentBalance::seqNo)
            .min(Integer::compareTo)
            .orElse(null);

        record RebatableItem(Long installmentId, int seqNo, BigDecimal rebatable) {
        }

        BigDecimal interestDueTillDate = zero;
        BigDecimal interestRunningPeriodEarned = zero;
        BigDecimal unearnedInterest = zero;
        List<RebatableItem> rebatables = new ArrayList<>();

        for (InstalmentBalance inst : dues.instalments()) {
            BigDecimal interestDue = Money.scale(inst.interestDue());
            BigDecimal interestPaid = Money.scale(inst.paidAmount().min(interestDue));
            BigDecimal instInterestUnpaid = Money.scale(interestDue.subtract(interestPaid).max(zero));

            if (!inst.dueDate().isAfter(d)) {
                interestDueTillDate = Money.scale(interestDueTillDate.add(instInterestUnpaid));
                rebatables.add(new RebatableItem(inst.installmentId(), inst.seqNo(), zero));
            } else if (runningSeqNo != null && inst.seqNo() == runningSeqNo) {
                LocalDate periodStart = inst.seqNo() == 1
                    ? disbursedOn
                    : dueBySeq.get(inst.seqNo() - 1);
                if (periodStart == null) {
                    throw new IllegalStateException(
                        "Cannot determine period start for instalment seqNo=" + inst.seqNo());
                }
                long elapsed = Math.max(0L, ChronoUnit.DAYS.between(periodStart, d));
                long length = Math.max(1L, ChronoUnit.DAYS.between(periodStart, inst.dueDate()));
                BigDecimal earned = elapsed >= length
                    ? interestDue
                    : interestDue.multiply(BigDecimal.valueOf(elapsed))
                        .divide(BigDecimal.valueOf(length), Money.SCALE, Money.ROUNDING);
                BigDecimal unearned = Money.scale(interestDue.subtract(earned).max(zero));
                BigDecimal rebatable = Money.scale(unearned.min(instInterestUnpaid));

                interestRunningPeriodEarned = Money.scale(
                    interestRunningPeriodEarned.add(instInterestUnpaid.subtract(rebatable).max(zero)));
                unearnedInterest = Money.scale(unearnedInterest.add(rebatable));
                rebatables.add(new RebatableItem(inst.installmentId(), inst.seqNo(), rebatable));
            } else {
                BigDecimal rebatable = Money.scale(interestDue.min(instInterestUnpaid));
                unearnedInterest = Money.scale(unearnedInterest.add(rebatable));
                rebatables.add(new RebatableItem(inst.installmentId(), inst.seqNo(), rebatable));
            }
        }

        BigDecimal rebateCap = Money.scale(
            unearnedInterest.multiply(capPercent).divide(HUNDRED, Money.SCALE, Money.ROUNDING));
        BigDecimal rebate = rebateOrNull == null ? rebateCap : Money.scale(rebateOrNull);
        if (rebate.compareTo(zero) < 0 || rebate.compareTo(rebateCap) > 0) {
            throw new IllegalArgumentException(
                "Rebate " + rebate + " must be between 0.00 and cap " + rebateCap);
        }

        BigDecimal interestCharged = Money.scale(interestUnpaid.subtract(rebate));
        BigDecimal settlementAmount = Money.scale(totalOutstanding.subtract(rebate));
        BigDecimal invariant = Money.scale(
            principalOutstanding.add(interestCharged).add(penaltyOutstanding).add(feeOutstanding));
        if (settlementAmount.compareTo(invariant) != 0) {
            throw new IllegalStateException(
                "Settlement invariant violated: " + settlementAmount + " != " + invariant);
        }

        Map<Long, BigDecimal> withheldByInstalment = new LinkedHashMap<>();
        BigDecimal remainingRebate = rebate;
        for (int idx = rebatables.size() - 1; idx >= 0; idx--) {
            if (remainingRebate.compareTo(zero) <= 0) {
                break;
            }
            RebatableItem item = rebatables.get(idx);
            BigDecimal take = Money.scale(remainingRebate.min(item.rebatable()));
            if (take.compareTo(zero) > 0) {
                withheldByInstalment.put(item.installmentId(), take);
                remainingRebate = Money.scale(remainingRebate.subtract(take));
            }
        }
        if (remainingRebate.compareTo(zero) != 0) {
            throw new IllegalStateException(
                "Rebate " + rebate + " could not be distributed across rebatable interest; remaining=" + remainingRebate);
        }

        return new ForeclosureFigures(
            d,
            principalOutstanding,
            interestDueTillDate,
            interestRunningPeriodEarned,
            interestUnpaid,
            unearnedInterest,
            rebateCap,
            rebate,
            interestCharged,
            penaltyOutstanding,
            feeOutstanding,
            totalOutstanding,
            settlementAmount,
            Map.copyOf(withheldByInstalment)
        );
    }
}
