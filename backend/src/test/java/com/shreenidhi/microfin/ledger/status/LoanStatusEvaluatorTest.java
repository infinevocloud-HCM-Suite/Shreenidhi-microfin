package com.shreenidhi.microfin.ledger.status;

import static org.assertj.core.api.Assertions.assertThat;

import com.shreenidhi.microfin.ledger.domain.InstallmentStatus;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.posting.InstalmentBalance;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class LoanStatusEvaluatorTest {

    private static final LocalDate D = LocalDate.of(2026, 4, 10);

    @Test // U1
    void dpdUsesOldestUnpaidPastDueInstalmentAndIgnoresTodayOrFuture() {
        List<InstalmentBalance> insts = List.of(
            inst(1, D.minusDays(5), "100.00", "0.00", "100.00", InstallmentStatus.PENDING),
            inst(2, D.minusDays(2), "100.00", "0.00", "100.00", InstallmentStatus.PENDING),
            inst(3, D, "100.00", "0.00", "100.00", InstallmentStatus.PENDING)
        );
        assertThat(LoanStatusEvaluator.dpd(insts, D)).isEqualTo(5);

        List<InstalmentBalance> allPaid = List.of(
            inst(1, D.minusDays(5), "100.00", "100.00", "0.00", InstallmentStatus.PAID)
        );
        assertThat(LoanStatusEvaluator.dpd(allPaid, D)).isZero();

        List<InstalmentBalance> onlyFuture = List.of(
            inst(1, D.plusDays(1), "100.00", "0.00", "100.00", InstallmentStatus.PENDING)
        );
        assertThat(LoanStatusEvaluator.dpd(onlyFuture, D)).isZero();
    }

    @Test // U2
    void dpdCountsPartlyPaidWithPositiveBalanceAndSkipsZeroBalance() {
        List<InstalmentBalance> partly = List.of(
            inst(1, D.minusDays(3), "100.00", "99.99", "0.01", InstallmentStatus.PARTLY_PAID),
            inst(2, D.minusDays(10), "100.00", "100.00", "0.00", InstallmentStatus.PAID)
        );
        assertThat(LoanStatusEvaluator.dpd(partly, D)).isEqualTo(3);
    }

    @Test // U3
    void evaluateMovesActiveToOverdueAndNpaAtThresholds() {
        StatusTerms terms = new StatusTerms(1, 90);
        BigDecimal owed = new BigDecimal("500.00");

        assertThat(LoanStatusEvaluator.evaluate(LoanStatus.ACTIVE, 0, owed, terms)).isEqualTo(LoanStatus.ACTIVE);
        assertThat(LoanStatusEvaluator.evaluate(LoanStatus.ACTIVE, 1, owed, terms)).isEqualTo(LoanStatus.OVERDUE);
        assertThat(LoanStatusEvaluator.evaluate(LoanStatus.ACTIVE, 90, owed, terms)).isEqualTo(LoanStatus.NPA);
    }

    @Test // U4
    void evaluateKeepsNpaStickyWhileDpdPositiveAndUpgradesAtZero() {
        StatusTerms terms = new StatusTerms(1, 90);
        BigDecimal owed = new BigDecimal("500.00");

        assertThat(LoanStatusEvaluator.evaluate(LoanStatus.NPA, 20, owed, terms)).isEqualTo(LoanStatus.NPA);
        assertThat(LoanStatusEvaluator.evaluate(LoanStatus.NPA, 0, owed, terms)).isEqualTo(LoanStatus.ACTIVE);
        assertThat(LoanStatusEvaluator.evaluate(LoanStatus.OVERDUE, 0, owed, terms)).isEqualTo(LoanStatus.ACTIVE);
    }

    @Test // U5
    void evaluateClosesAtZeroOutstandingAndRespectsCustomThresholds() {
        StatusTerms terms = new StatusTerms(3, 30);
        BigDecimal owed = new BigDecimal("100.00");

        assertThat(LoanStatusEvaluator.evaluate(LoanStatus.ACTIVE, 15, BigDecimal.ZERO, terms))
            .isEqualTo(LoanStatus.CLOSED);
        assertThat(LoanStatusEvaluator.evaluate(LoanStatus.OVERDUE, 15, new BigDecimal("0.00"), terms))
            .isEqualTo(LoanStatus.CLOSED);
        assertThat(LoanStatusEvaluator.evaluate(LoanStatus.NPA, 15, BigDecimal.ZERO, terms))
            .isEqualTo(LoanStatus.CLOSED);

        assertThat(LoanStatusEvaluator.evaluate(LoanStatus.ACTIVE, 2, owed, terms)).isEqualTo(LoanStatus.ACTIVE);
        assertThat(LoanStatusEvaluator.evaluate(LoanStatus.ACTIVE, 3, owed, terms)).isEqualTo(LoanStatus.OVERDUE);
        assertThat(LoanStatusEvaluator.evaluate(LoanStatus.ACTIVE, 30, owed, terms)).isEqualTo(LoanStatus.NPA);
    }

    private static InstalmentBalance inst(
        int seq,
        LocalDate dueDate,
        String amountDue,
        String paidAmount,
        String balance,
        InstallmentStatus status
    ) {
        return new InstalmentBalance(
            (long) seq,
            seq,
            dueDate,
            new BigDecimal(amountDue),
            BigDecimal.ZERO,
            new BigDecimal(amountDue),
            new BigDecimal(paidAmount),
            new BigDecimal(balance),
            status
        );
    }
}
