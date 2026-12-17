package com.shreenidhi.microfin.ledger.status;

import static org.assertj.core.api.Assertions.assertThat;

import com.shreenidhi.microfin.ledger.domain.ChargeType;
import com.shreenidhi.microfin.ledger.domain.InstallmentStatus;
import com.shreenidhi.microfin.ledger.posting.ChargeBalance;
import com.shreenidhi.microfin.ledger.posting.Dues;
import com.shreenidhi.microfin.ledger.posting.InstalmentBalance;
import com.shreenidhi.microfin.ledger.status.WriteOffCalculator.WriteOffSplit;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class WriteOffCalculatorTest {

    @Test // U6
    void splitComputesPrincipalInterestPenaltyAndFeeMatchingMaxCollectible() {
        List<InstalmentBalance> insts = List.of(
            new InstalmentBalance(
                1L, 1, LocalDate.of(2026, 3, 1),
                new BigDecimal("400.00"), new BigDecimal("100.00"),
                new BigDecimal("500.00"), new BigDecimal("40.00"),
                new BigDecimal("460.00"), InstallmentStatus.PARTLY_PAID),
            new InstalmentBalance(
                2L, 2, LocalDate.of(2026, 4, 1),
                new BigDecimal("400.00"), new BigDecimal("100.00"),
                new BigDecimal("500.00"), new BigDecimal("0.00"),
                new BigDecimal("500.00"), InstallmentStatus.PENDING)
        );
        List<ChargeBalance> charges = List.of(
            new ChargeBalance(10L, ChargeType.PENALTY, LocalDate.of(2026, 3, 15),
                new BigDecimal("50.00"), BigDecimal.ZERO, new BigDecimal("50.00")),
            new ChargeBalance(11L, ChargeType.BOUNCE, LocalDate.of(2026, 3, 16),
                new BigDecimal("25.00"), BigDecimal.ZERO, new BigDecimal("25.00")),
            new ChargeBalance(12L, ChargeType.OTHER_FEE, LocalDate.of(2026, 3, 17),
                new BigDecimal("30.00"), BigDecimal.ZERO, new BigDecimal("30.00"))
        );
        BigDecimal maxCollectible = new BigDecimal("1065.00");
        Dues dues = new Dues(
            new BigDecimal("960.00"), new BigDecimal("960.00"),
            new BigDecimal("105.00"), maxCollectible, maxCollectible,
            insts, charges
        );

        WriteOffSplit split = WriteOffCalculator.split(dues);
        assertThat(split.principal()).isEqualByComparingTo("800.00");
        assertThat(split.interest()).isEqualByComparingTo("160.00");
        assertThat(split.penalty()).isEqualByComparingTo("75.00");
        assertThat(split.fee()).isEqualByComparingTo("30.00");
        assertThat(split.total()).isEqualByComparingTo(maxCollectible);
        assertThat(split.total().scale()).isEqualTo(2);
    }

    @Test // U7
    void splitSetsInterestUnpaidToZeroWhenPaidExceedsInterest() {
        List<InstalmentBalance> insts = List.of(
            new InstalmentBalance(
                1L, 1, LocalDate.of(2026, 3, 1),
                new BigDecimal("400.00"), new BigDecimal("100.00"),
                new BigDecimal("500.00"), new BigDecimal("250.00"),
                new BigDecimal("250.00"), InstallmentStatus.PARTLY_PAID)
        );
        Dues dues = new Dues(
            new BigDecimal("250.00"), new BigDecimal("250.00"),
            BigDecimal.ZERO, new BigDecimal("250.00"), new BigDecimal("250.00"),
            insts, List.of()
        );

        WriteOffSplit split = WriteOffCalculator.split(dues);
        assertThat(split.interest()).isEqualByComparingTo("0.00");
        assertThat(split.principal()).isEqualByComparingTo("250.00");
        assertThat(split.total()).isEqualByComparingTo("250.00");
    }
}
