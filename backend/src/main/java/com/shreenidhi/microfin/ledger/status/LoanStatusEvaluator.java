package com.shreenidhi.microfin.ledger.status;

import com.shreenidhi.microfin.common.money.Money;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.posting.InstalmentBalance;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/** Pure loan status and days-past-due evaluator (T-11 rules 1–3). */
public final class LoanStatusEvaluator {

    public static final Set<LoanStatus> OPEN_STATUSES =
        EnumSet.of(LoanStatus.ACTIVE, LoanStatus.OVERDUE, LoanStatus.NPA);

    private LoanStatusEvaluator() {
    }

    public static boolean isOpen(LoanStatus status) {
        return status != null && OPEN_STATUSES.contains(status);
    }

    /**
     * DPD on date {@code asOf}: {@code asOf - min(dueDate)} in days over instalments with
     * {@code balance > 0} and {@code dueDate < asOf}. Charges never count towards DPD.
     */
    public static int dpd(List<InstalmentBalance> instalments, LocalDate asOf) {
        LocalDate oldestDue = null;
        for (InstalmentBalance inst : instalments) {
            if (inst.balance() != null
                && Money.scale(inst.balance()).compareTo(BigDecimal.ZERO) > 0
                && inst.dueDate().isBefore(asOf)) {
                if (oldestDue == null || inst.dueDate().isBefore(oldestDue)) {
                    oldestDue = inst.dueDate();
                }
            }
        }
        if (oldestDue == null) {
            return 0;
        }
        return (int) ChronoUnit.DAYS.between(oldestDue, asOf);
    }

    /** Target status for an open loan ({@code ACTIVE}, {@code OVERDUE}, {@code NPA}), including sticky NPA. */
    public static LoanStatus evaluate(LoanStatus current, int dpd, BigDecimal outstanding, StatusTerms terms) {
        if (!isOpen(current)) {
            throw new IllegalArgumentException("Evaluator applies only to open statuses, got: " + current);
        }
        if (Money.scale(outstanding).compareTo(BigDecimal.ZERO) <= 0) {
            return LoanStatus.CLOSED;
        }
        if (dpd >= terms.npaAfterDays()) {
            return LoanStatus.NPA;
        }
        if (current == LoanStatus.NPA && dpd > 0) {
            return LoanStatus.NPA;
        }
        if (dpd >= terms.overdueAfterDays()) {
            return LoanStatus.OVERDUE;
        }
        return LoanStatus.ACTIVE;
    }
}
