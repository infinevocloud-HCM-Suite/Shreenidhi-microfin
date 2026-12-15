package com.shreenidhi.microfin.ledger.penalty;

import com.shreenidhi.microfin.common.money.Money;
import com.shreenidhi.microfin.core.products.ProductCatalog.PenaltyRuleView;
import com.shreenidhi.microfin.core.products.ProductCatalog.PenaltySlabView;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Pure static calculations for penalty days past due, accrued slab totals, and caps. */
public final class PenaltyCalculator {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private PenaltyCalculator() {
    }

    /** Days past due after subtracting the penalty rule's grace days. */
    public static long dpd(LocalDate dueDate, LocalDate runDate, int graceDays) {
        return ChronoUnit.DAYS.between(dueDate, runDate) - graceDays;
    }

    /** Penalty date of a {@code MONTHLY_FLAT} calendar month: month end plus grace days. */
    public static LocalDate penaltyDate(YearMonth period, int graceDays) {
        return period.atEndOfMonth().plusDays(graceDays);
    }

    /**
     * Calendar months eligible for {@code MONTHLY_FLAT} evaluation up to {@code runDate},
     * ordered oldest first.
     */
    public static List<YearMonth> duePeriods(
        LocalDate firstDue,
        LocalDate penaltyStart,
        LocalDate endDate,
        boolean stopAtEnd,
        int graceDays,
        LocalDate runDate
    ) {
        if (firstDue == null) {
            return List.of();
        }
        LocalDate anchor = (penaltyStart != null && penaltyStart.isAfter(firstDue)) ? penaltyStart : firstDue;
        YearMonth current = YearMonth.from(anchor);
        List<YearMonth> periods = new ArrayList<>();
        while (!penaltyDate(current, graceDays).isAfter(runDate)) {
            if (stopAtEnd && endDate != null && current.atDay(1).isAfter(endDate)) {
                break;
            }
            periods.add(current);
            current = current.plusMonths(1);
        }
        return periods;
    }

    /**
     * Non-decreasing accrued slab penalty for {@code dpd}. Per-day slabs sum over covered days;
     * flat slabs replace the running sum only if higher ({@code max}).
     */
    public static BigDecimal accrued(PenaltyRuleView rule, long dpd) {
        if (dpd <= 0 || rule.slabs() == null || rule.slabs().isEmpty()) {
            return Money.scale(BigDecimal.ZERO);
        }
        List<PenaltySlabView> sorted = rule.slabs().stream()
            .sorted(Comparator.comparingInt(PenaltySlabView::fromDay))
            .toList();
        BigDecimal sum = BigDecimal.ZERO;
        for (PenaltySlabView slab : sorted) {
            if (slab.fromDay() > dpd) {
                break;
            }
            if (slab.amountPerDay() != null) {
                long to = slab.toDay() == null ? dpd : Math.min(dpd, slab.toDay());
                long days = to - slab.fromDay() + 1;
                if (days > 0) {
                    sum = sum.add(slab.amountPerDay().multiply(BigDecimal.valueOf(days)));
                }
            } else if (slab.flatAmount() != null) {
                sum = sum.max(slab.flatAmount());
            }
        }
        return Money.scale(sum);
    }

    /** Rule 10: {@code min(accrued(dpd), capTotal(base))}; the accrued amount when no cap is set. */
    public static BigDecimal cappedAccrued(PenaltyRuleView rule, long dpd, BigDecimal base) {
        BigDecimal accrued = accrued(rule, dpd);
        BigDecimal cap = capTotal(rule, base);
        return cap == null ? accrued : Money.scale(accrued.min(cap));
    }

    /** Effective cap for a target, or {@code null} when neither cap field is set. */
    public static BigDecimal capTotal(PenaltyRuleView rule, BigDecimal base) {
        BigDecimal cap = rule.capAmount() == null ? null : Money.scale(rule.capAmount());
        if (rule.capPercentOfEmi() != null && base != null) {
            BigDecimal pctCap = rule.capPercentOfEmi()
                .multiply(base)
                .divide(HUNDRED, 2, RoundingMode.HALF_UP);
            cap = cap == null ? pctCap : cap.min(pctCap);
        }
        return cap;
    }
}
