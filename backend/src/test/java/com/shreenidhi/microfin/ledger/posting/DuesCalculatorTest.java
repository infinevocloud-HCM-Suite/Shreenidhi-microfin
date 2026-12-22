package com.shreenidhi.microfin.ledger.posting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.shreenidhi.microfin.ledger.domain.AllocationKind;
import com.shreenidhi.microfin.ledger.domain.ChargeType;
import com.shreenidhi.microfin.ledger.domain.InstallmentStatus;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanInstallment;
import com.shreenidhi.microfin.ledger.posting.PlannedAllocation.TargetKind;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Test;

class DuesCalculatorTest {

    @Test // U1
    void computeDueVsOutstanding() {
        LocalDate asOf = LocalDate.of(2026, 2, 20);
        List<BusinessLoanInstallment> rows = List.of(
            inst(1L, 1, LocalDate.of(2026, 2, 18), "273.97", "49.32", "323.29", "100.00", InstallmentStatus.PARTLY_PAID),
            inst(2L, 2, LocalDate.of(2026, 2, 20), "273.97", "49.32", "323.29", "0.00", InstallmentStatus.PENDING),
            inst(3L, 3, LocalDate.of(2026, 2, 21), "273.97", "49.32", "323.29", "0.00", InstallmentStatus.PENDING),
            inst(4L, 4, LocalDate.of(2026, 2, 22), "273.97", "49.32", "323.29", "0.00", InstallmentStatus.PENDING),
            inst(5L, 5, LocalDate.of(2026, 2, 23), "273.97", "49.32", "323.29", "0.00", InstallmentStatus.PENDING)
        );
        // Only open positive charges (waived/zero-balance charges are excluded before compute)
        List<ChargeBalance> charges = List.of(
            new ChargeBalance(10L, ChargeType.PENALTY, LocalDate.of(2026, 2, 18), new BigDecimal("50.00"), BigDecimal.ZERO, new BigDecimal("50.00")),
            new ChargeBalance(11L, ChargeType.PENALTY, LocalDate.of(2026, 2, 19), new BigDecimal("25.00"), new BigDecimal("25.00"), BigDecimal.ZERO)
        );

        Dues dues = DuesCalculator.compute(rows, charges, asOf);
        assertThat(dues.instalmentDue()).isEqualByComparingTo("546.58"); // 223.29 + 323.29
        assertThat(dues.instalmentOutstanding()).isEqualByComparingTo("1516.45"); // 223.29 + 4 * 323.29
        assertThat(dues.chargesDue()).isEqualByComparingTo("50.00");
        assertThat(dues.totalDue()).isEqualByComparingTo("596.58");
        assertThat(dues.maxCollectible()).isEqualByComparingTo("1566.45");
    }

    @Test // U2
    void penaltyFirstThenOldest() {
        LocalDate asOf = LocalDate.of(2026, 2, 20);
        List<BusinessLoanInstallment> rows = List.of(
            inst(1L, 1, LocalDate.of(2026, 2, 19), "273.97", "49.32", "323.29", "0.00", InstallmentStatus.PENDING),
            inst(2L, 2, LocalDate.of(2026, 2, 20), "273.97", "49.32", "323.29", "0.00", InstallmentStatus.PENDING)
        );
        // Newer id (20) has older chargedOn -> must be settled first; tie on chargedOn breaks by id
        List<ChargeBalance> charges = List.of(
            new ChargeBalance(10L, ChargeType.OTHER_FEE, LocalDate.of(2026, 2, 18), new BigDecimal("40.00"), BigDecimal.ZERO, new BigDecimal("40.00")),
            new ChargeBalance(20L, ChargeType.PENALTY, LocalDate.of(2026, 2, 15), new BigDecimal("30.00"), BigDecimal.ZERO, new BigDecimal("30.00"))
        );

        Dues dues = DuesCalculator.compute(rows, charges, asOf);
        AllocationPlan plan = DuesCalculator.plan(dues, new BigDecimal("100.00"), false);

        assertThat(plan.allocations()).hasSize(3);
        assertThat(plan.allocations().get(0)).isEqualTo(
            new PlannedAllocation(TargetKind.CHARGE, 20L, AllocationKind.PENALTY, new BigDecimal("30.00")));
        assertThat(plan.allocations().get(1)).isEqualTo(
            new PlannedAllocation(TargetKind.CHARGE, 10L, AllocationKind.FEE, new BigDecimal("40.00")));
        assertThat(plan.allocations().get(2)).isEqualTo(
            new PlannedAllocation(TargetKind.INSTALMENT, 1L, AllocationKind.INTEREST, new BigDecimal("30.00")));
    }

    @Test // U3
    void interestThenPrincipalWithinRow() {
        LocalDate asOf = LocalDate.of(2026, 2, 20);
        Dues dues1 = DuesCalculator.compute(List.of(
            inst(1L, 1, asOf, "273.97", "49.32", "323.29", "0.00", InstallmentStatus.PENDING)
        ), List.of(), asOf);

        AllocationPlan p1 = DuesCalculator.plan(dues1, new BigDecimal("60.00"), false);
        assertThat(p1.allocations()).containsExactly(
            new PlannedAllocation(TargetKind.INSTALMENT, 1L, AllocationKind.INTEREST, new BigDecimal("49.32")),
            new PlannedAllocation(TargetKind.INSTALMENT, 1L, AllocationKind.PRINCIPAL, new BigDecimal("10.68"))
        );

        Dues dues2 = DuesCalculator.compute(List.of(
            inst(1L, 1, asOf, "273.97", "49.32", "323.29", "100.00", InstallmentStatus.PARTLY_PAID)
        ), List.of(), asOf);
        AllocationPlan p2 = DuesCalculator.plan(dues2, new BigDecimal("50.00"), false);
        assertThat(p2.allocations()).containsExactly(
            new PlannedAllocation(TargetKind.INSTALMENT, 1L, AllocationKind.PRINCIPAL, new BigDecimal("50.00"))
        );
    }

    @Test // U4
    void emiOnlySkipsCharges() {
        LocalDate asOf = LocalDate.of(2026, 2, 20);
        Dues dues = DuesCalculator.compute(
            List.of(inst(1L, 1, asOf, "273.97", "49.32", "323.29", "0.00", InstallmentStatus.PENDING)),
            List.of(new ChargeBalance(9L, ChargeType.PENALTY, asOf.minusDays(2), new BigDecimal("50.00"), BigDecimal.ZERO, new BigDecimal("50.00"))),
            asOf);

        AllocationPlan plan = DuesCalculator.plan(dues, new BigDecimal("100.00"), true);
        assertThat(plan.penaltyApplied()).isEqualByComparingTo("0.00");
        assertThat(plan.feeApplied()).isEqualByComparingTo("0.00");
        assertThat(plan.interestApplied()).isEqualByComparingTo("49.32");
        assertThat(plan.principalApplied()).isEqualByComparingTo("50.68");
        assertThat(plan.allocations()).noneMatch(a -> a.targetKind() == TargetKind.CHARGE);
    }

    @Test // U5
    void workedExample() {
        LocalDate asOf = LocalDate.of(2026, 2, 20);
        List<BusinessLoanInstallment> rows = new ArrayList<>();
        // Rows 31..365 open (row 31 due 2026-02-15 partly paid 100.00; rows 32..35 due Feb 16..19; row 36 due today; 37..365 future)
        rows.add(inst(31L, 31, LocalDate.of(2026, 2, 15), "273.97", "49.32", "323.29", "100.00", InstallmentStatus.PARTLY_PAID));
        for (int seq = 32; seq <= 365; seq++) {
            LocalDate due = LocalDate.of(2026, 2, 15).plusDays(seq - 31L);
            String amt = seq == 365 ? "322.44" : "323.29";
            String prin = seq == 365 ? "274.92" : "273.97";
            String intr = seq == 365 ? "47.52" : "49.32";
            rows.add(inst((long) seq, seq, due, prin, intr, amt, "0.00", InstallmentStatus.PENDING));
        }
        List<ChargeBalance> charges = List.of(
            new ChargeBalance(101L, ChargeType.PENALTY, LocalDate.of(2026, 2, 18), new BigDecimal("50.00"), BigDecimal.ZERO, new BigDecimal("50.00"))
        );

        Dues dues = DuesCalculator.compute(rows, charges, asOf);
        assertThat(dues.instalmentDue()).isEqualByComparingTo("1839.74");
        assertThat(dues.chargesDue()).isEqualByComparingTo("50.00");

        AllocationPlan plan = DuesCalculator.plan(dues, new BigDecimal("1000.00"), false);
        assertThat(plan.allocations()).hasSize(8);
        assertThat(plan.penaltyApplied()).isEqualByComparingTo("50.00");
        assertThat(plan.feeApplied()).isEqualByComparingTo("0.00");
        assertThat(plan.interestApplied()).isEqualByComparingTo("147.96");
        assertThat(plan.principalApplied()).isEqualByComparingTo("802.04");
        assertThat(plan.total()).isEqualByComparingTo("1000.00");
        // Row 34 gets 49.32 interest + 30.81 principal = 80.13
        assertThat(plan.allocations().get(6)).isEqualTo(
            new PlannedAllocation(TargetKind.INSTALMENT, 34L, AllocationKind.INTEREST, new BigDecimal("49.32")));
        assertThat(plan.allocations().get(7)).isEqualTo(
            new PlannedAllocation(TargetKind.INSTALMENT, 34L, AllocationKind.PRINCIPAL, new BigDecimal("30.81")));

        AllocationPlan emiOnlyPlan = DuesCalculator.plan(dues, new BigDecimal("1000.00"), true);
        assertThat(emiOnlyPlan.penaltyApplied()).isEqualByComparingTo("0.00");
        assertThat(emiOnlyPlan.interestApplied()).isEqualByComparingTo("147.96");
        assertThat(emiOnlyPlan.principalApplied()).isEqualByComparingTo("852.04");
        assertThat(emiOnlyPlan.allocations().getLast()).isEqualTo(
            new PlannedAllocation(TargetKind.INSTALMENT, 34L, AllocationKind.PRINCIPAL, new BigDecimal("80.81")));
    }

    @Test // U6
    void planAlwaysSumsToAmount() {
        Random rng = new Random(42L);
        LocalDate asOf = LocalDate.of(2026, 2, 20);
        for (int trial = 0; trial < 300; trial++) {
            int rowCount = 1 + rng.nextInt(12);
            List<BusinessLoanInstallment> rows = new ArrayList<>();
            for (int seq = 1; seq <= rowCount; seq++) {
                BigDecimal prin = BigDecimal.valueOf(100 + rng.nextInt(400), 2).multiply(new BigDecimal("100")).setScale(2);
                BigDecimal intr = BigDecimal.valueOf(10 + rng.nextInt(80), 2).multiply(new BigDecimal("100")).setScale(2);
                BigDecimal amt = prin.add(intr);
                BigDecimal paid = rng.nextBoolean() ? BigDecimal.ZERO : BigDecimal.valueOf(rng.nextInt(amt.movePointRight(2).intValue()), 2);
                rows.add(inst((long) seq, seq, asOf.minusDays(rowCount - seq - 2L),
                    prin.toPlainString(), intr.toPlainString(), amt.toPlainString(), paid.toPlainString(),
                    paid.compareTo(BigDecimal.ZERO) > 0 ? InstallmentStatus.PARTLY_PAID : InstallmentStatus.PENDING));
            }
            int chargeCount = rng.nextInt(4);
            List<ChargeBalance> charges = new ArrayList<>();
            for (int c = 1; c <= chargeCount; c++) {
                BigDecimal amt = BigDecimal.valueOf(500 + rng.nextInt(10000), 2);
                BigDecimal paid = BigDecimal.valueOf(rng.nextInt(amt.movePointRight(2).intValue()), 2);
                charges.add(new ChargeBalance((long) c, c % 2 == 0 ? ChargeType.PENALTY : ChargeType.PROCESSING_FEE,
                    asOf.minusDays(c), amt, paid, amt.subtract(paid)));
            }
            Dues dues = DuesCalculator.compute(rows, charges, asOf);
            boolean emiOnly = rng.nextBoolean();
            BigDecimal cap = emiOnly ? dues.instalmentOutstanding() : dues.maxCollectible();
            if (cap.compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }
            int maxPaise = cap.movePointRight(2).intValue();
            BigDecimal amount = BigDecimal.valueOf(1 + rng.nextInt(maxPaise), 2);

            AllocationPlan plan = DuesCalculator.plan(dues, amount, emiOnly);
            assertThat(plan.total()).isEqualByComparingTo(amount);
            assertThat(plan.allocations()).allSatisfy(a -> assertThat(a.amount()).isPositive());
        }
    }

    @Test // U7
    void earlyPaymentRunsIntoFutureRows() {
        LocalDate asOf = LocalDate.of(2026, 2, 20);
        List<BusinessLoanInstallment> rows = List.of(
            inst(1L, 1, LocalDate.of(2026, 2, 21), "273.97", "49.32", "323.29", "0.00", InstallmentStatus.PENDING),
            inst(2L, 2, LocalDate.of(2026, 2, 22), "273.97", "49.32", "323.29", "0.00", InstallmentStatus.PENDING),
            inst(3L, 3, LocalDate.of(2026, 2, 23), "273.97", "49.32", "323.29", "0.00", InstallmentStatus.PENDING)
        );
        Dues dues = DuesCalculator.compute(rows, List.of(), asOf);
        assertThat(dues.instalmentDue()).isEqualByComparingTo("0.00");

        BigDecimal twoAndHalf = new BigDecimal("808.23"); // 323.29 * 2 + 161.65
        AllocationPlan plan = DuesCalculator.plan(dues, twoAndHalf, false);
        assertThat(plan.total()).isEqualByComparingTo(twoAndHalf);
        assertThat(plan.allocations()).hasSize(6);
        assertThat(plan.allocations().get(4).amount()).isEqualByComparingTo("49.32");
        assertThat(plan.allocations().get(5).amount()).isEqualByComparingTo("112.33");
    }

    @Test // T-12 U8
    void planSettlementClearsChargesAndWithholdsRebatePerInstalment() {
        LocalDate asOf = LocalDate.of(2026, 2, 10);
        List<BusinessLoanInstallment> rows = List.of(
            inst(1L, 1, LocalDate.of(2026, 2, 20), "1000.00", "200.00", "1200.00", "0.00", InstallmentStatus.PENDING),
            inst(2L, 2, LocalDate.of(2026, 3, 20), "1000.00", "200.00", "1200.00", "0.00", InstallmentStatus.PENDING)
        );
        List<ChargeBalance> charges = List.of(
            new ChargeBalance(10L, ChargeType.PENALTY, LocalDate.of(2026, 2, 1), new BigDecimal("100.00"), BigDecimal.ZERO, new BigDecimal("100.00")),
            new ChargeBalance(11L, ChargeType.OTHER_FEE, LocalDate.of(2026, 2, 2), new BigDecimal("50.00"), BigDecimal.ZERO, new BigDecimal("50.00"))
        );
        Dues dues = DuesCalculator.compute(rows, charges, asOf);
        Map<Long, BigDecimal> withheld = Map.of(
            1L, new BigDecimal("50.00"),
            2L, new BigDecimal("200.00")
        );
        BigDecimal settlementAmount = new BigDecimal("2300.00"); // 2550 - 250

        AllocationPlan plan = DuesCalculator.planSettlement(dues, settlementAmount, withheld);
        assertThat(plan.penaltyApplied()).isEqualByComparingTo("100.00");
        assertThat(plan.feeApplied()).isEqualByComparingTo("50.00");
        assertThat(plan.interestApplied()).isEqualByComparingTo("150.00");
        assertThat(plan.principalApplied()).isEqualByComparingTo("2000.00");

        Dues after = DuesCalculator.projectAfter(dues, plan, asOf);
        assertThat(after.chargesDue()).isEqualByComparingTo("0.00");
        assertThat(after.instalments()).hasSize(2);
        assertThat(after.instalments().get(0).balance()).isEqualByComparingTo("50.00");
        assertThat(after.instalments().get(1).balance()).isEqualByComparingTo("200.00");

        assertThatThrownBy(() -> DuesCalculator.planSettlement(dues, new BigDecimal("2299.00"), withheld))
            .isInstanceOf(IllegalArgumentException.class);
    }

    private static BusinessLoanInstallment inst(
        Long id,
        int seq,
        LocalDate due,
        String principalDue,
        String interestDue,
        String amountDue,
        String paidAmount,
        InstallmentStatus status
    ) {
        BusinessLoanInstallment i = new BusinessLoanInstallment();
        i.setId(id);
        i.setLoanId(1L);
        i.setSeqNo(seq);
        i.setDueDate(due);
        i.setPrincipalDue(new BigDecimal(principalDue));
        i.setInterestDue(new BigDecimal(interestDue));
        i.setAmountDue(new BigDecimal(amountDue));
        i.setPaidAmount(new BigDecimal(paidAmount));
        i.setStatus(status);
        return i;
    }
}
