package com.shreenidhi.microfin.ledger.penalty;

import static org.assertj.core.api.Assertions.assertThat;

import com.shreenidhi.microfin.core.products.ProductCatalog.PenaltyRuleView;
import com.shreenidhi.microfin.core.products.ProductCatalog.PenaltySlabView;
import com.shreenidhi.microfin.core.products.api.PenaltyRuleType;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import org.junit.jupiter.api.Test;

class PenaltyCalculatorTest {

    @Test // U1
    void dpdAndGrace() {
        LocalDate due = LocalDate.of(2026, 3, 7);
        assertThat(PenaltyCalculator.dpd(due, LocalDate.of(2026, 3, 8), 0)).isEqualTo(1L);
        assertThat(PenaltyCalculator.dpd(due, LocalDate.of(2026, 3, 8), 3)).isEqualTo(-2L);
        assertThat(PenaltyCalculator.dpd(due, LocalDate.of(2026, 3, 11), 3)).isEqualTo(1L);
    }

    @Test // U2
    void penaltyDate() {
        assertThat(PenaltyCalculator.penaltyDate(YearMonth.of(2026, 1), 0))
            .isEqualTo(LocalDate.of(2026, 1, 31));
        assertThat(PenaltyCalculator.penaltyDate(YearMonth.of(2026, 1), 5))
            .isEqualTo(LocalDate.of(2026, 2, 5));
        assertThat(PenaltyCalculator.penaltyDate(YearMonth.of(2026, 2), 0))
            .isEqualTo(LocalDate.of(2026, 2, 28));
    }

    @Test // U3
    void slabAccrued() {
        PenaltyRuleView seeded = new PenaltyRuleView(
            PenaltyRuleType.PER_DAY_SLAB,
            null,
            0,
            null,
            null,
            false,
            List.of(
                new PenaltySlabView(1, 7, new BigDecimal("5.00"), null),
                new PenaltySlabView(8, 30, new BigDecimal("10.00"), null),
                new PenaltySlabView(31, null, null, new BigDecimal("300.00"))
            )
        );
        assertThat(PenaltyCalculator.accrued(seeded, 1)).isEqualByComparingTo("5.00");
        assertThat(PenaltyCalculator.accrued(seeded, 5)).isEqualByComparingTo("25.00");
        assertThat(PenaltyCalculator.accrued(seeded, 7)).isEqualByComparingTo("35.00");
        assertThat(PenaltyCalculator.accrued(seeded, 8)).isEqualByComparingTo("45.00");
        assertThat(PenaltyCalculator.accrued(seeded, 30)).isEqualByComparingTo("265.00");
        assertThat(PenaltyCalculator.accrued(seeded, 31)).isEqualByComparingTo("300.00");
        assertThat(PenaltyCalculator.accrued(seeded, 400)).isEqualByComparingTo("300.00");

        PenaltyRuleView lowerFlat = new PenaltyRuleView(
            PenaltyRuleType.PER_DAY_SLAB,
            null,
            0,
            null,
            null,
            false,
            List.of(
                new PenaltySlabView(1, 7, new BigDecimal("5.00"), null),
                new PenaltySlabView(8, 30, new BigDecimal("10.00"), null),
                new PenaltySlabView(31, null, null, new BigDecimal("200.00"))
            )
        );
        assertThat(PenaltyCalculator.accrued(lowerFlat, 31)).isEqualByComparingTo("265.00");
    }

    @Test // U4
    void capTotal() {
        PenaltyRuleView amountOnly = new PenaltyRuleView(
            PenaltyRuleType.PER_DAY_SLAB, null, 0, new BigDecimal("100.00"), null, false, List.of());
        assertThat(PenaltyCalculator.capTotal(amountOnly, new BigDecimal("715.38")))
            .isEqualByComparingTo("100.00");

        PenaltyRuleView pctOnly = new PenaltyRuleView(
            PenaltyRuleType.PER_DAY_SLAB, null, 0, null, new BigDecimal("50.00"), false, List.of());
        assertThat(PenaltyCalculator.capTotal(pctOnly, new BigDecimal("715.38")))
            .isEqualByComparingTo("357.69");

        PenaltyRuleView both = new PenaltyRuleView(
            PenaltyRuleType.PER_DAY_SLAB, null, 0, new BigDecimal("100.00"), new BigDecimal("50.00"), false, List.of());
        assertThat(PenaltyCalculator.capTotal(both, new BigDecimal("715.38")))
            .isEqualByComparingTo("100.00");

        PenaltyRuleView none = new PenaltyRuleView(
            PenaltyRuleType.PER_DAY_SLAB, null, 0, null, null, false, List.of());
        assertThat(PenaltyCalculator.capTotal(none, new BigDecimal("715.38"))).isNull();

        PenaltyRuleView slabWithCap = new PenaltyRuleView(
            PenaltyRuleType.PER_DAY_SLAB,
            null,
            0,
            new BigDecimal("100.00"),
            null,
            false,
            List.of(
                new PenaltySlabView(1, 7, new BigDecimal("5.00"), null),
                new PenaltySlabView(8, 30, new BigDecimal("10.00"), null)
            )
        );
        // min(accrued, cap) applied by production code: day 30 accrues 265.00 -> capped at 100.00; day 8 stays 45.00
        assertThat(PenaltyCalculator.cappedAccrued(slabWithCap, 30, new BigDecimal("715.38")))
            .isEqualByComparingTo("100.00");
        assertThat(PenaltyCalculator.cappedAccrued(slabWithCap, 8, new BigDecimal("715.38")))
            .isEqualByComparingTo("45.00");
        // percent cap on the base: 10 % of 715.38 = 71.54 < 100.00 and < 265.00
        PenaltyRuleView slabPctCap = new PenaltyRuleView(
            PenaltyRuleType.PER_DAY_SLAB, null, 0, null, new BigDecimal("10.00"), false, slabWithCap.slabs());
        assertThat(PenaltyCalculator.cappedAccrued(slabPctCap, 30, new BigDecimal("715.38")))
            .isEqualByComparingTo("71.54");
        // no cap -> accrued unchanged
        PenaltyRuleView slabNoCap = new PenaltyRuleView(
            PenaltyRuleType.PER_DAY_SLAB, null, 0, null, null, false, slabWithCap.slabs());
        assertThat(PenaltyCalculator.cappedAccrued(slabNoCap, 30, new BigDecimal("715.38")))
            .isEqualByComparingTo("265.00");
    }
}
