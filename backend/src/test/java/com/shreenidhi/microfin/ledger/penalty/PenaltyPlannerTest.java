package com.shreenidhi.microfin.ledger.penalty;

import static org.assertj.core.api.Assertions.assertThat;

import com.shreenidhi.microfin.core.products.ProductCatalog.PenaltyRuleView;
import com.shreenidhi.microfin.core.products.ProductCatalog.PenaltySlabView;
import com.shreenidhi.microfin.core.products.api.PenaltyRuleType;
import com.shreenidhi.microfin.ledger.domain.ChargeType;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

class PenaltyPlannerTest {

    private final PenaltyPlanner planner = new PenaltyPlanner();

    private static PenaltyRuleView monthlyFlatRule(boolean stopAtEnd) {
        return new PenaltyRuleView(
            PenaltyRuleType.MONTHLY_FLAT, new BigDecimal("500.00"), 0, null, null, stopAtEnd, List.of());
    }

    private static PenaltyRuleView seededSlabRule(BigDecimal capAmount, boolean stopAtEnd) {
        return new PenaltyRuleView(
            PenaltyRuleType.PER_DAY_SLAB,
            null,
            0,
            capAmount,
            null,
            stopAtEnd,
            List.of(
                new PenaltySlabView(1, 7, new BigDecimal("5.00"), null),
                new PenaltySlabView(8, 30, new BigDecimal("10.00"), null),
                new PenaltySlabView(31, null, null, new BigDecimal("300.00"))
            )
        );
    }

    private static LoanSnapshot businessLoan(LocalDate start, LocalDate end, LocalDate penaltyStart) {
        return new LoanSnapshot(1L, LoanStatus.ACTIVE, start, end, penaltyStart, new BigDecimal("323.29"), 1L);
    }

    private static LoanSnapshot groupLoan(LocalDate start, LocalDate end, LocalDate penaltyStart) {
        return new LoanSnapshot(2L, LoanStatus.ACTIVE, start, end, penaltyStart, new BigDecimal("715.38"), 2L);
    }

    private static List<InstalmentSnapshot> dailyRows(LocalDate start, int count, Function<LocalDate, BigDecimal> paidLookup) {
        List<InstalmentSnapshot> rows = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            rows.add(new InstalmentSnapshot((long) (i + 1), i + 1, start.plusDays(i), new BigDecimal("323.29"), paidLookup));
        }
        return rows;
    }

    private static List<InstalmentSnapshot> weeklyRows(LocalDate firstDue, int count, Function<LocalDate, BigDecimal> paidLookup) {
        List<InstalmentSnapshot> rows = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            rows.add(new InstalmentSnapshot((long) (i + 1), i + 1, firstDue.plusWeeks(i), new BigDecimal("715.38"), paidLookup));
        }
        return rows;
    }

    @Test // U5
    void monthlyFlatFirstRun() {
        LoanSnapshot loan = businessLoan(LocalDate.of(2026, 1, 16), LocalDate.of(2027, 1, 15), null);
        List<InstalmentSnapshot> rows = dailyRows(LocalDate.of(2026, 1, 16), 30, d -> BigDecimal.ZERO);
        PenaltyRuleView rule = monthlyFlatRule(false);

        assertThat(planner.plan(loan, rows, List.of(), rule, LocalDate.of(2026, 1, 30)).charges()).isEmpty();

        PenaltyPlan onDate = planner.plan(loan, rows, List.of(), rule, LocalDate.of(2026, 1, 31));
        assertThat(onDate.charges()).hasSize(1);
        assertThat(onDate.charges().get(0).amount()).isEqualByComparingTo("500.00");
        assertThat(onDate.charges().get(0).periodKey()).isEqualTo("2026-01");
        assertThat(onDate.charges().get(0).chargedOn()).isEqualTo(LocalDate.of(2026, 1, 31));

        PenaltyPlan feb1 = planner.plan(loan, rows, List.of(), rule, LocalDate.of(2026, 2, 1));
        assertThat(feb1.charges()).hasSize(1);
        assertThat(feb1.charges().get(0).periodKey()).isEqualTo("2026-01");
    }

    @Test // U6
    void monthlyFlatPaidInTime() {
        LoanSnapshot loan = businessLoan(LocalDate.of(2026, 1, 16), LocalDate.of(2027, 1, 15), null);
        List<InstalmentSnapshot> paidInTime = dailyRows(
            LocalDate.of(2026, 1, 16), 20,
            d -> d.isBefore(LocalDate.of(2026, 1, 31)) ? BigDecimal.ZERO : new BigDecimal("323.29")
        );
        assertThat(planner.plan(loan, paidInTime, List.of(), monthlyFlatRule(false), LocalDate.of(2026, 2, 2)).charges())
            .isEmpty();

        List<InstalmentSnapshot> paidLate = dailyRows(
            LocalDate.of(2026, 1, 16), 20,
            d -> d.isAfter(LocalDate.of(2026, 1, 31)) ? new BigDecimal("323.29") : BigDecimal.ZERO
        );
        PenaltyPlan plan = planner.plan(loan, paidLate, List.of(), monthlyFlatRule(false), LocalDate.of(2026, 2, 2));
        assertThat(plan.charges()).hasSize(1);
        assertThat(plan.charges().get(0).periodKey()).isEqualTo("2026-01");
    }

    @Test // U7
    void monthlyFlatCatchUp() {
        LoanSnapshot loan = businessLoan(LocalDate.of(2025, 12, 15), LocalDate.of(2026, 12, 14), null);
        List<InstalmentSnapshot> rows = dailyRows(LocalDate.of(2026, 1, 1), 60, d -> BigDecimal.ZERO);

        PenaltyPlan catchUp = planner.plan(loan, rows, List.of(), monthlyFlatRule(false), LocalDate.of(2026, 3, 1));
        assertThat(catchUp.charges()).extracting(PlannedCharge::periodKey).containsExactly("2026-01", "2026-02");

        List<ChargeSnapshot> existing = List.of(
            new ChargeSnapshot(10L, ChargeType.PENALTY, null, "2026-01", new BigDecimal("500.00"), null)
        );
        PenaltyPlan second = planner.plan(loan, rows, existing, monthlyFlatRule(false), LocalDate.of(2026, 3, 1));
        assertThat(second.charges()).extracting(PlannedCharge::periodKey).containsExactly("2026-02");
    }

    @Test // U8
    void perMissedInstalment() {
        LoanSnapshot loan = groupLoan(LocalDate.of(2026, 1, 13), LocalDate.of(2027, 1, 12), null);
        List<InstalmentSnapshot> rows = weeklyRows(LocalDate.of(2026, 1, 14), 4, d -> BigDecimal.ZERO);
        PenaltyRuleView rule = new PenaltyRuleView(
            PenaltyRuleType.PER_MISSED_INSTALMENT, new BigDecimal("50.00"), 0, null, null, false, List.of());

        PenaltyPlan day1 = planner.plan(loan, rows, List.of(), rule, LocalDate.of(2026, 1, 15));
        assertThat(day1.charges()).hasSize(1);
        assertThat(day1.charges().get(0).amount()).isEqualByComparingTo("50.00");
        assertThat(day1.charges().get(0).periodKey()).isEqualTo("2026-01-14");

        List<ChargeSnapshot> existing = List.of(
            new ChargeSnapshot(1L, ChargeType.PENALTY, 1L, "2026-01-14", new BigDecimal("50.00"), null)
        );
        PenaltyPlan nextWeek = planner.plan(loan, rows, existing, rule, LocalDate.of(2026, 1, 22));
        assertThat(nextWeek.charges()).hasSize(1);
        assertThat(nextWeek.charges().get(0).installmentId()).isEqualTo(2L);
    }

    @Test // U9
    void slabDeltas() {
        LoanSnapshot loan = groupLoan(LocalDate.of(2026, 1, 13), LocalDate.of(2027, 1, 12), null);
        List<InstalmentSnapshot> rows = weeklyRows(LocalDate.of(2026, 1, 14), 2, d -> BigDecimal.ZERO);
        PenaltyRuleView rule = seededSlabRule(null, false);

        PenaltyPlan p1 = planner.plan(loan, rows, List.of(), rule, LocalDate.of(2026, 1, 15));
        assertThat(p1.charges()).hasSize(1);
        assertThat(p1.charges().get(0).amount()).isEqualByComparingTo("5.00");

        // Every night ran up to dpd 7 -> 35.00 charged on row 1; run on 01-22 (dpd 8 -> 45.00) -> delta 10.00 + row 2 (5.00)
        List<ChargeSnapshot> charged35 = List.of(
            new ChargeSnapshot(1L, ChargeType.PENALTY, 1L, "2026-01-21", new BigDecimal("35.00"), null)
        );
        PenaltyPlan p8 = planner.plan(loan, rows, charged35, rule, LocalDate.of(2026, 1, 22));
        assertThat(p8.charges()).hasSize(2);
        assertThat(p8.charges().get(0).amount()).isEqualByComparingTo("10.00");
        assertThat(p8.charges().get(1).amount()).isEqualByComparingTo("5.00");

        // Missed nights 01-16..01-21: only 5.00 charged -> delta 40.00 on 01-22
        List<ChargeSnapshot> charged5 = List.of(
            new ChargeSnapshot(1L, ChargeType.PENALTY, 1L, "2026-01-15", new BigDecimal("5.00"), null)
        );
        PenaltyPlan catchUp = planner.plan(loan, rows, charged5, rule, LocalDate.of(2026, 1, 22));
        assertThat(catchUp.charges().get(0).amount()).isEqualByComparingTo("40.00");

        // Day 31 (2026-02-14): accrued 300, charged 265 -> 35.00
        List<ChargeSnapshot> charged265 = List.of(
            new ChargeSnapshot(1L, ChargeType.PENALTY, 1L, "2026-02-13", new BigDecimal("265.00"), null)
        );
        PenaltyPlan day31 = planner.plan(loan, List.of(rows.get(0)), charged265, rule, LocalDate.of(2026, 2, 14));
        assertThat(day31.charges()).hasSize(1);
        assertThat(day31.charges().get(0).amount()).isEqualByComparingTo("35.00");

        // Day 32: delta 0 -> nothing
        List<ChargeSnapshot> charged300 = List.of(
            new ChargeSnapshot(1L, ChargeType.PENALTY, 1L, "2026-02-14", new BigDecimal("300.00"), null)
        );
        assertThat(planner.plan(loan, List.of(rows.get(0)), charged300, rule, LocalDate.of(2026, 2, 15)).charges())
            .isEmpty();
    }

    @Test // U10
    void stopsAndSkips() {
        // balance 0 as at run -> none (no penalty_start_date, so only the balance check can stop it)
        LoanSnapshot openLoan = groupLoan(LocalDate.of(2026, 1, 13), LocalDate.of(2027, 1, 12), null);
        List<InstalmentSnapshot> paidRows = weeklyRows(LocalDate.of(2026, 1, 14), 1, d -> new BigDecimal("715.38"));
        assertThat(planner.plan(openLoan, paidRows, List.of(), seededSlabRule(null, false), LocalDate.of(2026, 1, 25)).charges())
            .isEmpty();
        // control: the same loan unpaid on the same run date is charged
        List<InstalmentSnapshot> unpaidRows = weeklyRows(LocalDate.of(2026, 1, 14), 1, d -> BigDecimal.ZERO);
        assertThat(planner.plan(openLoan, unpaidRows, List.of(), seededSlabRule(null, false), LocalDate.of(2026, 1, 25)).charges())
            .hasSize(1);

        // penalty_start_date after due_date -> skipped
        LoanSnapshot loan = groupLoan(LocalDate.of(2026, 1, 13), LocalDate.of(2026, 2, 1), LocalDate.of(2026, 1, 20));
        assertThat(planner.plan(loan, unpaidRows, List.of(), seededSlabRule(null, false), LocalDate.of(2026, 1, 25)).charges())
            .isEmpty();

        // stopAtEndDate and run > end_date -> none
        LoanSnapshot endedLoan = groupLoan(LocalDate.of(2026, 1, 13), LocalDate.of(2026, 1, 20), null);
        assertThat(planner.plan(endedLoan, unpaidRows, List.of(), seededSlabRule(null, true), LocalDate.of(2026, 1, 25)).charges())
            .isEmpty();

        // NONE -> none
        PenaltyRuleView noneRule = new PenaltyRuleView(PenaltyRuleType.NONE, null, 0, null, null, false, List.of());
        assertThat(planner.plan(endedLoan, unpaidRows, List.of(), noneRule, LocalDate.of(2026, 1, 25)).charges())
            .isEmpty();

        // cap 100 -> charges stop at 100
        LoanSnapshot uncappedEnd = groupLoan(LocalDate.of(2026, 1, 13), LocalDate.of(2027, 1, 12), null);
        PenaltyPlan capped = planner.plan(uncappedEnd, unpaidRows, List.of(), seededSlabRule(new BigDecimal("100.00"), false), LocalDate.of(2026, 2, 14));
        assertThat(capped.charges()).hasSize(1);
        assertThat(capped.charges().get(0).amount()).isEqualByComparingTo("100.00");

        // second run with 100 already charged -> writes nothing
        List<ChargeSnapshot> charged100 = List.of(
            new ChargeSnapshot(1L, ChargeType.PENALTY, 1L, "2026-02-14", new BigDecimal("100.00"), null)
        );
        assertThat(planner.plan(uncappedEnd, unpaidRows, charged100, seededSlabRule(new BigDecimal("100.00"), false), LocalDate.of(2026, 2, 15)).charges())
            .isEmpty();
    }

    @Test // U11
    void monthlyStartAfterMonthEnd() {
        LoanSnapshot loan = businessLoan(LocalDate.of(2026, 2, 10), LocalDate.of(2027, 2, 9), null);
        List<InstalmentSnapshot> rows = dailyRows(LocalDate.of(2026, 2, 10), 20, d -> BigDecimal.ZERO);

        PenaltyPlan plan = planner.plan(loan, rows, List.of(), monthlyFlatRule(false), LocalDate.of(2026, 3, 1));
        assertThat(plan.charges()).extracting(PlannedCharge::periodKey).containsExactly("2026-02");

        List<InstalmentSnapshot> paidRows = dailyRows(LocalDate.of(2026, 2, 10), 20, d -> new BigDecimal("323.29"));
        assertThat(planner.plan(loan, paidRows, List.of(), monthlyFlatRule(false), LocalDate.of(2026, 3, 1)).charges())
            .isEmpty();
    }
}
