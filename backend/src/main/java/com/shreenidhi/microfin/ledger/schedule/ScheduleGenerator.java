package com.shreenidhi.microfin.ledger.schedule;

import com.shreenidhi.microfin.common.money.Money;
import com.shreenidhi.microfin.ledger.domain.InterestMethod;
import com.shreenidhi.microfin.ledger.domain.RepaymentFrequency;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Pure deterministic repayment schedule generator shared by business and group loans. */
public final class ScheduleGenerator {

    private ScheduleGenerator() {
    }

    /** Computes due dates and reconciles rounding remainders onto the last instalment. */
    public static ScheduleResult generate(ScheduleRequest req) {
        Objects.requireNonNull(req, "request must not be null");
        if (req.interestMethod() != InterestMethod.FLAT) {
            throw new ScheduleException(
                ScheduleException.INTEREST_METHOD_UNSUPPORTED,
                "interestMethod",
                "Unsupported interest method: " + req.interestMethod());
        }
        Objects.requireNonNull(req.disbursedOn(), "disbursedOn must not be null");
        Objects.requireNonNull(req.frequency(), "frequency must not be null");

        InterestResult interest = InterestCalculator.flat(
            req.principal(), req.interestRate(), req.rateBasis(), req.tenureMonths());

        LocalDate startDate = req.disbursedOn().plusDays(1);
        LocalDate endDate = req.disbursedOn().plusMonths(req.tenureMonths());

        List<LocalDate> dueDates = collectDueDates(req, startDate, endDate);
        int count = dueDates.size();
        if (count == 0) {
            throw new ScheduleException(
                ScheduleException.SCHEDULE_EMPTY,
                "No collection dates exist in the schedule window");
        }

        BigDecimal countBd = BigDecimal.valueOf(count);
        BigDecimal priorCountBd = BigDecimal.valueOf(count - 1L);
        BigDecimal totalReceivable = interest.totalReceivable();
        BigDecimal principal = Money.scale(req.principal());

        BigDecimal instalment = totalReceivable.divide(countBd, Money.SCALE, Money.ROUNDING);
        BigDecimal lastInstalment = Money.scale(totalReceivable.subtract(instalment.multiply(priorCountBd)));
        if (instalment.compareTo(BigDecimal.ZERO) <= 0 || lastInstalment.compareTo(BigDecimal.ZERO) <= 0) {
            throw new ScheduleException(
                ScheduleException.SCHEDULE_TOO_SMALL,
                "amount",
                "Instalment amount must be greater than zero across all rows");
        }

        BigDecimal principalPerRow = principal.divide(countBd, Money.SCALE, Money.ROUNDING);
        BigDecimal interestPerRow = Money.scale(instalment.subtract(principalPerRow));
        BigDecimal lastPrincipal = Money.scale(principal.subtract(principalPerRow.multiply(priorCountBd)));
        BigDecimal lastInterest = Money.scale(lastInstalment.subtract(lastPrincipal));

        List<ScheduleRow> rows = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            boolean isLast = (i == count - 1);
            rows.add(new ScheduleRow(
                i + 1,
                dueDates.get(i),
                isLast ? lastPrincipal : principalPerRow,
                isLast ? lastInterest : interestPerRow,
                isLast ? lastInstalment : instalment
            ));
        }

        return new ScheduleResult(interest, startDate, endDate, count, instalment, lastInstalment, rows);
    }

    private static List<LocalDate> collectDueDates(ScheduleRequest req, LocalDate startDate, LocalDate endDate) {
        List<LocalDate> dates = new ArrayList<>();
        if (req.frequency() == RepaymentFrequency.DAILY) {
            for (LocalDate d = startDate; !d.isAfter(endDate); d = d.plusDays(1)) {
                if (isCollectionDay(d, req)) {
                    dates.add(d);
                }
            }
            return dates;
        }

        LocalDate first = req.firstDueDate();
        if (first == null || !first.isAfter(req.disbursedOn()) || first.isAfter(endDate)) {
            throw new ScheduleException(
                ScheduleException.FIRST_DUE_INVALID,
                "firstDueDate",
                "firstDueDate must be after disbursedOn and not after schedule endDate");
        }

        for (int k = 0; ; k++) {
            LocalDate due = switch (req.frequency()) {
                case WEEKLY -> first.plusDays(7L * k);
                case FORTNIGHTLY -> first.plusDays(14L * k);
                case MONTHLY -> first.plusMonths(k);
                case DAILY -> throw new IllegalStateException("Unexpected DAILY frequency");
            };
            if (due.isAfter(endDate)) {
                break;
            }
            // Non-daily due dates stay on their anchor date even on Sundays or holidays (rule 5).
            dates.add(due);
        }
        return dates;
    }

    private static boolean isCollectionDay(LocalDate date, ScheduleRequest req) {
        if (req.skipSundays() && date.getDayOfWeek() == DayOfWeek.SUNDAY) {
            return false;
        }
        return !(req.skipHolidays() && req.calendar() != null && req.calendar().isHoliday(date));
    }
}
