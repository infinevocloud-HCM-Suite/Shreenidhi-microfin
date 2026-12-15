package com.shreenidhi.microfin.ledger.penalty;

import com.shreenidhi.microfin.common.money.Money;
import com.shreenidhi.microfin.core.products.ProductCatalog.PenaltyRuleView;
import com.shreenidhi.microfin.core.products.api.PenaltyRuleType;
import com.shreenidhi.microfin.ledger.domain.ChargeType;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import org.springframework.stereotype.Component;

/** Pure planner evaluating penalty charges for a loan on a run date without repository access. */
@Component
public class PenaltyPlanner {

    public static final Set<LoanStatus> OPEN_STATUSES = EnumSet.of(
        LoanStatus.ACTIVE,
        LoanStatus.OVERDUE,
        LoanStatus.NPA
    );

    public PenaltyPlan plan(
        LoanSnapshot loan,
        List<InstalmentSnapshot> rows,
        List<ChargeSnapshot> existing,
        PenaltyRuleView rule,
        LocalDate runDate
    ) {
        if (loan == null || rule == null || rule.ruleType() == PenaltyRuleType.NONE) {
            return PenaltyPlan.empty();
        }
        if (!OPEN_STATUSES.contains(loan.status()) || rows == null || rows.isEmpty()) {
            return PenaltyPlan.empty();
        }
        List<ChargeSnapshot> safeExisting = existing == null ? List.of() : existing;
        return switch (rule.ruleType()) {
            case NONE -> PenaltyPlan.empty();
            case MONTHLY_FLAT -> planMonthlyFlat(loan, rows, safeExisting, rule, runDate);
            case PER_MISSED_INSTALMENT -> planPerMissedInstalment(loan, rows, safeExisting, rule, runDate);
            case PER_DAY_SLAB -> planPerDaySlab(loan, rows, safeExisting, rule, runDate);
        };
    }

    private PenaltyPlan planMonthlyFlat(
        LoanSnapshot loan,
        List<InstalmentSnapshot> rows,
        List<ChargeSnapshot> existing,
        PenaltyRuleView rule,
        LocalDate runDate
    ) {
        if (rule.amount() == null || rule.amount().compareTo(BigDecimal.ZERO) <= 0) {
            return PenaltyPlan.empty();
        }
        LocalDate firstDue = rows.stream()
            .map(InstalmentSnapshot::dueDate)
            .min(LocalDate::compareTo)
            .orElse(null);
        List<YearMonth> periods = PenaltyCalculator.duePeriods(
            firstDue,
            loan.penaltyStartDate(),
            loan.endDate(),
            rule.stopAtEndDate(),
            rule.graceDays(),
            runDate
        );
        if (periods.isEmpty()) {
            return PenaltyPlan.empty();
        }
        BigDecimal cap = PenaltyCalculator.capTotal(rule, loan.instalmentAmount());
        BigDecimal baseAmount = Money.scale(rule.amount());
        BigDecimal amount = cap == null ? baseAmount : baseAmount.min(cap);
        if (amount.compareTo(BigDecimal.ZERO) <= 0) {
            return PenaltyPlan.empty();
        }

        List<PlannedCharge> planned = new ArrayList<>();
        for (YearMonth period : periods) {
            String periodKey = period.toString();
            boolean alreadyCharged = existing.stream().anyMatch(c ->
                c.chargeType() == ChargeType.PENALTY
                    && c.installmentId() == null
                    && periodKey.equals(c.periodKey())
            );
            if (alreadyCharged) {
                continue;
            }
            LocalDate monthEnd = period.atEndOfMonth();
            if (loan.startDate() != null && loan.startDate().isAfter(monthEnd)) {
                continue;
            }
            if (loan.penaltyStartDate() != null && monthEnd.isBefore(loan.penaltyStartDate())) {
                continue;
            }
            LocalDate pDate = PenaltyCalculator.penaltyDate(period, rule.graceDays());
            boolean anyUnpaid = rows.stream()
                .filter(r -> !r.dueDate().isAfter(monthEnd))
                .filter(r -> loan.penaltyStartDate() == null || !r.dueDate().isBefore(loan.penaltyStartDate()))
                .anyMatch(r -> r.amountDue().subtract(r.paidAsAt(pDate)).compareTo(BigDecimal.ZERO) > 0);
            if (anyUnpaid) {
                String reason = "Monthly penalty "
                    + period.getMonth().getDisplayName(TextStyle.SHORT, Locale.ENGLISH)
                    + " " + period.getYear();
                planned.add(new PlannedCharge(null, periodKey, amount, pDate, reason, null));
            }
        }
        return new PenaltyPlan(planned);
    }

    private PenaltyPlan planPerMissedInstalment(
        LoanSnapshot loan,
        List<InstalmentSnapshot> rows,
        List<ChargeSnapshot> existing,
        PenaltyRuleView rule,
        LocalDate runDate
    ) {
        if (rule.amount() == null || rule.amount().compareTo(BigDecimal.ZERO) <= 0) {
            return PenaltyPlan.empty();
        }
        if (rule.stopAtEndDate() && loan.endDate() != null && runDate.isAfter(loan.endDate())) {
            return PenaltyPlan.empty();
        }
        List<PlannedCharge> planned = new ArrayList<>();
        for (InstalmentSnapshot row : rows) {
            if (loan.penaltyStartDate() != null && row.dueDate().isBefore(loan.penaltyStartDate())) {
                continue;
            }
            long dpd = PenaltyCalculator.dpd(row.dueDate(), runDate, rule.graceDays());
            if (dpd < 1) {
                continue;
            }
            boolean alreadyCharged = existing.stream().anyMatch(c ->
                c.chargeType() == ChargeType.PENALTY && Objects.equals(c.installmentId(), row.id())
            );
            if (alreadyCharged) {
                continue;
            }
            if (row.amountDue().subtract(row.paidAsAt(runDate)).compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }
            BigDecimal cap = PenaltyCalculator.capTotal(rule, row.amountDue());
            BigDecimal baseAmount = Money.scale(rule.amount());
            BigDecimal amount = cap == null ? baseAmount : baseAmount.min(cap);
            if (amount.compareTo(BigDecimal.ZERO) > 0) {
                String reason = "Missed instalment " + row.seqNo() + " due " + row.dueDate();
                planned.add(new PlannedCharge(row.id(), row.dueDate().toString(), amount, runDate, reason, dpd));
            }
        }
        return new PenaltyPlan(planned);
    }

    private PenaltyPlan planPerDaySlab(
        LoanSnapshot loan,
        List<InstalmentSnapshot> rows,
        List<ChargeSnapshot> existing,
        PenaltyRuleView rule,
        LocalDate runDate
    ) {
        if (rule.stopAtEndDate() && loan.endDate() != null && runDate.isAfter(loan.endDate())) {
            return PenaltyPlan.empty();
        }
        List<PlannedCharge> planned = new ArrayList<>();
        for (InstalmentSnapshot row : rows) {
            if (loan.penaltyStartDate() != null && row.dueDate().isBefore(loan.penaltyStartDate())) {
                continue;
            }
            long dpd = PenaltyCalculator.dpd(row.dueDate(), runDate, rule.graceDays());
            if (dpd < 1) {
                continue;
            }
            if (row.amountDue().subtract(row.paidAsAt(runDate)).compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }
            BigDecimal accrued = PenaltyCalculator.accrued(rule, dpd);
            BigDecimal cap = PenaltyCalculator.capTotal(rule, row.amountDue());
            BigDecimal target = cap == null ? accrued : accrued.min(cap);
            BigDecimal charged = existing.stream()
                .filter(c -> c.chargeType() == ChargeType.PENALTY && Objects.equals(c.installmentId(), row.id()))
                .map(ChargeSnapshot::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal delta = Money.scale(target.subtract(charged));
            if (delta.compareTo(BigDecimal.ZERO) > 0) {
                String reason = "Late " + dpd + " days: instalment " + row.seqNo() + " due " + row.dueDate();
                planned.add(new PlannedCharge(row.id(), runDate.toString(), delta, runDate, reason, dpd));
            }
        }
        return new PenaltyPlan(planned);
    }
}
