package com.shreenidhi.microfin.ledger.foreclosure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.shreenidhi.microfin.ledger.domain.ChargeType;
import com.shreenidhi.microfin.ledger.domain.InstallmentStatus;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanInstallment;
import com.shreenidhi.microfin.ledger.posting.ChargeBalance;
import com.shreenidhi.microfin.ledger.posting.Dues;
import com.shreenidhi.microfin.ledger.posting.DuesCalculator;
import com.shreenidhi.microfin.ledger.posting.InstalmentBalance;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class ForeclosureCalculatorTest {

    @Test // U1
    void monthlyFlatWorkedExample() {
        LocalDate disbursed = LocalDate.of(2026, 1, 1);
        List<BusinessLoanInstallment> rows = new ArrayList<>();
        // Monthly schedule using 30-day periods for exact period length 30 in period 4
        for (int seq = 1; seq <= 12; seq++) {
            LocalDate due = disbursed.plusDays(seq * 30L);
            boolean paid = seq <= 3;
            rows.add(inst(
                (long) seq,
                seq,
                due,
                "1000.00",
                "200.00",
                "1200.00",
                paid ? "1200.00" : "0.00",
                paid ? InstallmentStatus.PAID : InstallmentStatus.PENDING
            ));
        }
        LocalDate d = disbursed.plusDays(3 * 30L + 10L); // 10 days into period 4 of 30
        Dues dues = DuesCalculator.compute(rows, List.of(), d);
        List<InstalmentBalance> all = ForeclosureSupport.toInstalmentBalances(rows);

        ForeclosureFigures figures = ForeclosureCalculator.compute(
            dues, all, disbursed, d, new BigDecimal("100.00"), null);

        assertThat(figures.interestDueTillDate()).isEqualByComparingTo("0.00");
        assertThat(figures.interestRunningPeriodEarned()).isEqualByComparingTo("66.67");
        assertThat(figures.unearnedInterest()).isEqualByComparingTo("1733.33");
        assertThat(figures.rebateCap()).isEqualByComparingTo("1733.33");
        assertThat(figures.rebate()).isEqualByComparingTo("1733.33");
        assertThat(figures.principalOutstanding()).isEqualByComparingTo("9000.00");
        assertThat(figures.interestCharged()).isEqualByComparingTo("66.67");
        assertThat(figures.settlementAmount()).isEqualByComparingTo("9066.67");
    }

    @Test // U2
    void dailyBusinessLoanOnPreviousDueDateRebatesWholeRunningDay() {
        LocalDate disbursed = LocalDate.of(2026, 1, 1);
        List<BusinessLoanInstallment> rows = List.of(
            inst(1L, 1, LocalDate.of(2026, 1, 2), "500.00", "20.00", "520.00", "520.00", InstallmentStatus.PAID),
            inst(2L, 2, LocalDate.of(2026, 1, 3), "500.00", "20.00", "520.00", "0.00", InstallmentStatus.PENDING),
            inst(3L, 3, LocalDate.of(2026, 1, 4), "500.00", "20.00", "520.00", "0.00", InstallmentStatus.PENDING)
        );
        LocalDate d = LocalDate.of(2026, 1, 2); // previous due date -> elapsed = 0 for period 2
        Dues dues = DuesCalculator.compute(rows, List.of(), d);
        List<InstalmentBalance> all = ForeclosureSupport.toInstalmentBalances(rows);

        ForeclosureFigures figures = ForeclosureCalculator.compute(
            dues, all, disbursed, d, new BigDecimal("100.00"), null);

        assertThat(figures.interestRunningPeriodEarned()).isEqualByComparingTo("0.00");
        assertThat(figures.unearnedInterest()).isEqualByComparingTo("40.00");
        assertThat(figures.rebate()).isEqualByComparingTo("40.00");
        assertThat(figures.settlementAmount()).isEqualByComparingTo("1000.00");
    }

    @Test // U3
    void afterLastDueDateUnearnedIsZero() {
        LocalDate disbursed = LocalDate.of(2026, 1, 1);
        List<BusinessLoanInstallment> rows = List.of(
            inst(1L, 1, LocalDate.of(2026, 2, 1), "1000.00", "200.00", "1200.00", "0.00", InstallmentStatus.OVERDUE),
            inst(2L, 2, LocalDate.of(2026, 3, 1), "1000.00", "200.00", "1200.00", "0.00", InstallmentStatus.OVERDUE)
        );
        LocalDate d = LocalDate.of(2026, 4, 1);
        Dues dues = DuesCalculator.compute(rows, List.of(), d);
        List<InstalmentBalance> all = ForeclosureSupport.toInstalmentBalances(rows);

        ForeclosureFigures figures = ForeclosureCalculator.compute(
            dues, all, disbursed, d, new BigDecimal("100.00"), null);

        assertThat(figures.unearnedInterest()).isEqualByComparingTo("0.00");
        assertThat(figures.rebate()).isEqualByComparingTo("0.00");
        assertThat(figures.settlementAmount()).isEqualByComparingTo("2400.00");
    }

    @Test // U4
    void capFiftyPercentAndOverrideValidation() {
        LocalDate disbursed = LocalDate.of(2026, 1, 1);
        List<BusinessLoanInstallment> rows = List.of(
            inst(1L, 1, LocalDate.of(2026, 1, 31), "1000.00", "200.00", "1200.00", "1200.00", InstallmentStatus.PAID),
            inst(2L, 2, LocalDate.of(2026, 3, 2), "1000.00", "200.00", "1200.00", "0.00", InstallmentStatus.PENDING),
            inst(3L, 3, LocalDate.of(2026, 4, 1), "1000.00", "200.00", "1200.00", "0.00", InstallmentStatus.PENDING)
        );
        LocalDate d = LocalDate.of(2026, 2, 10); // 10/30 into period 2 -> earned 66.67, unearned 133.33 + 200 = 333.33
        Dues dues = DuesCalculator.compute(rows, List.of(), d);
        List<InstalmentBalance> all = ForeclosureSupport.toInstalmentBalances(rows);

        ForeclosureFigures halfCap = ForeclosureCalculator.compute(
            dues, all, disbursed, d, new BigDecimal("50.00"), null);
        // 333.33 * 50 / 100 = 166.665 -> HALF_UP = 166.67
        assertThat(halfCap.rebateCap()).isEqualByComparingTo("166.67");
        assertThat(halfCap.rebate()).isEqualByComparingTo("166.67");

        ForeclosureFigures overridden = ForeclosureCalculator.compute(
            dues, all, disbursed, d, new BigDecimal("50.00"), new BigDecimal("100.00"));
        assertThat(overridden.rebate()).isEqualByComparingTo("100.00");

        assertThatThrownBy(() -> ForeclosureCalculator.compute(
            dues, all, disbursed, d, new BigDecimal("50.00"), new BigDecimal("166.68")))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test // U5
    void prePaidInterestLimitsRebatableToUnpaidInterestOnly() {
        LocalDate disbursed = LocalDate.of(2026, 1, 1);
        List<BusinessLoanInstallment> rows = List.of(
            inst(1L, 1, LocalDate.of(2026, 1, 31), "1000.00", "200.00", "1200.00", "1200.00", InstallmentStatus.PAID),
            // Advance payment of 150 on period 2 (paid 150 out of 200 interest -> 50 unpaid interest left)
            inst(2L, 2, LocalDate.of(2026, 3, 2), "1000.00", "200.00", "1200.00", "150.00", InstallmentStatus.PARTLY_PAID)
        );
        LocalDate d = LocalDate.of(2026, 1, 31); // elapsed = 0 -> full 200 unearned, but only 50 interest unpaid!
        Dues dues = DuesCalculator.compute(rows, List.of(), d);
        List<InstalmentBalance> all = ForeclosureSupport.toInstalmentBalances(rows);

        ForeclosureFigures figures = ForeclosureCalculator.compute(
            dues, all, disbursed, d, new BigDecimal("100.00"), null);

        assertThat(figures.unearnedInterest()).isEqualByComparingTo("50.00");
        assertThat(figures.rebate()).isEqualByComparingTo("50.00");
        assertThat(figures.settlementAmount()).isEqualByComparingTo("1000.00");
    }

    @Test // U6
    void withheldSpreadFromHighestSeqDownLeavesEarliestUnwithheld() {
        LocalDate disbursed = LocalDate.of(2026, 1, 1);
        List<BusinessLoanInstallment> rows = List.of(
            inst(10L, 1, LocalDate.of(2026, 2, 1), "1000.00", "200.00", "1200.00", "0.00", InstallmentStatus.PENDING),
            inst(20L, 2, LocalDate.of(2026, 3, 1), "1000.00", "200.00", "1200.00", "0.00", InstallmentStatus.PENDING),
            inst(30L, 3, LocalDate.of(2026, 4, 1), "1000.00", "200.00", "1200.00", "0.00", InstallmentStatus.PENDING)
        );
        LocalDate d = LocalDate.of(2026, 1, 1); // unearned = 600.00
        Dues dues = DuesCalculator.compute(rows, List.of(), d);
        List<InstalmentBalance> all = ForeclosureSupport.toInstalmentBalances(rows);

        ForeclosureFigures figures = ForeclosureCalculator.compute(
            dues, all, disbursed, d, new BigDecimal("100.00"), new BigDecimal("250.00"));

        assertThat(figures.withheldByInstalment()).containsEntry(30L, new BigDecimal("200.00"));
        assertThat(figures.withheldByInstalment()).containsEntry(20L, new BigDecimal("50.00"));
        assertThat(figures.withheldByInstalment()).doesNotContainKey(10L);
        BigDecimal sum = figures.withheldByInstalment().values().stream()
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(sum).isEqualByComparingTo("250.00");
    }

    @Test // U7
    void penaltiesAndFeesIncludedAndInvariantHolds() {
        LocalDate disbursed = LocalDate.of(2026, 1, 1);
        List<BusinessLoanInstallment> rows = List.of(
            inst(1L, 1, LocalDate.of(2026, 2, 1), "1000.00", "200.00", "1200.00", "0.00", InstallmentStatus.OVERDUE),
            inst(2L, 2, LocalDate.of(2026, 3, 1), "1000.00", "200.00", "1200.00", "0.00", InstallmentStatus.PENDING)
        );
        List<ChargeBalance> charges = List.of(
            new ChargeBalance(100L, ChargeType.PENALTY, LocalDate.of(2026, 2, 5), new BigDecimal("150.00"), BigDecimal.ZERO, new BigDecimal("150.00")),
            new ChargeBalance(101L, ChargeType.BOUNCE, LocalDate.of(2026, 2, 6), new BigDecimal("250.00"), BigDecimal.ZERO, new BigDecimal("250.00")),
            new ChargeBalance(102L, ChargeType.OTHER_FEE, LocalDate.of(2026, 2, 7), new BigDecimal("75.00"), BigDecimal.ZERO, new BigDecimal("75.00"))
        );
        LocalDate d = LocalDate.of(2026, 2, 1);
        Dues dues = DuesCalculator.compute(rows, charges, d);
        List<InstalmentBalance> all = ForeclosureSupport.toInstalmentBalances(rows);

        ForeclosureFigures figures = ForeclosureCalculator.compute(
            dues, all, disbursed, d, new BigDecimal("100.00"), null);

        assertThat(figures.penaltyOutstanding()).isEqualByComparingTo("400.00");
        assertThat(figures.feeOutstanding()).isEqualByComparingTo("75.00");
        assertThat(figures.totalOutstanding()).isEqualByComparingTo("2875.00");
        assertThat(figures.rebate()).isEqualByComparingTo("200.00");
        assertThat(figures.settlementAmount()).isEqualByComparingTo("2675.00");
        assertThat(figures.settlementAmount()).isEqualByComparingTo(
            figures.principalOutstanding()
                .add(figures.interestCharged())
                .add(figures.penaltyOutstanding())
                .add(figures.feeOutstanding()));
    }

    private static BusinessLoanInstallment inst(
        Long id, int seq, LocalDate due, String p, String i, String total, String paid, InstallmentStatus status
    ) {
        BusinessLoanInstallment row = new BusinessLoanInstallment();
        row.setId(id);
        row.setLoanId(1L);
        row.setSeqNo(seq);
        row.setDueDate(due);
        row.setPrincipalDue(new BigDecimal(p));
        row.setInterestDue(new BigDecimal(i));
        row.setAmountDue(new BigDecimal(total));
        row.setPaidAmount(new BigDecimal(paid));
        row.setStatus(status);
        return row;
    }
}
