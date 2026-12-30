package com.shreenidhi.microfin.ledger.schedule;

import static org.assertj.core.api.Assertions.assertThat;

import com.shreenidhi.microfin.ledger.domain.RateBasis;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class LegacyFlatInterestTest {

    @Test
    void storedRateThatFitsAsMonthlyIsKeptAsMonthly() {
        // T-14 rule 16 as first approved: 10000 x 2 x 3 / 100 = 600 (group fixture ML-10)
        LegacyFlatInterest.Terms t = LegacyFlatInterest.resolve(
            new BigDecimal("10000.00"), new BigDecimal("2.0000"), 3, new BigDecimal("600.00"));
        assertThat(t).isNotNull();
        assertThat(t.basis()).isEqualTo(RateBasis.MONTHLY);
        assertThat(t.rate()).isEqualByComparingTo("2.0000");
        assertThat(t.legacyRate()).isNull();
    }

    @Test
    void twelveMonthOneTimeInterestIsAnnualAtTheSameRateAndNotListed() {
        LegacyFlatInterest.Terms t = LegacyFlatInterest.resolve(
            new BigDecimal("100000.00"), new BigDecimal("20"), 12, new BigDecimal("20000.00"));
        assertThat(t).isNotNull();
        assertThat(t.basis()).isEqualTo(RateBasis.ANNUAL);
        assertThat(t.rate()).isEqualByComparingTo("20.0000");
        assertThat(t.legacyRate()).isNull();
    }

    @Test
    void fifteenMonthFlatInterestBecomesAnnualAtRateTimesTwelveOverTenure() {
        // 20% flat over 15 months = 16% annual: 50000 x 16 / 12 / 100 x 15 = 10000
        LegacyFlatInterest.Terms t = LegacyFlatInterest.resolve(
            new BigDecimal("50000.00"), new BigDecimal("20"), 15, new BigDecimal("10000.00"));
        assertThat(t).isNotNull();
        assertThat(t.basis()).isEqualTo(RateBasis.ANNUAL);
        assertThat(t.rate()).isEqualByComparingTo("16.0000");
        assertThat(t.legacyRate()).isEqualByComparingTo("20");
    }

    @Test
    void eighteenMonthFlatInterestAtFifteenPercentIsTenPercentAnnual() {
        LegacyFlatInterest.Terms t = LegacyFlatInterest.resolve(
            new BigDecimal("30000.00"), new BigDecimal("15"), 18, new BigDecimal("4500.00"));
        assertThat(t).isNotNull();
        assertThat(t.basis()).isEqualTo(RateBasis.ANNUAL);
        assertThat(t.rate()).isEqualByComparingTo("10.0000");
    }

    @Test
    void storedInterestThatNoBasisReproducesIsNotGuessed() {
        // 20% over 18 months: 13.3333 annual gives 19999.95 on 100000, not 20000, so the loan is listed instead
        assertThat(LegacyFlatInterest.resolve(
            new BigDecimal("100000.00"), new BigDecimal("20"), 18, new BigDecimal("20000.00"))).isNull();
        // stored interest that is simply wrong
        assertThat(LegacyFlatInterest.resolve(
            new BigDecimal("100000.00"), new BigDecimal("20"), 12, new BigDecimal("21000.00"))).isNull();
    }

    @Test
    void missingInputsGiveNull() {
        assertThat(LegacyFlatInterest.resolve(null, BigDecimal.TEN, 12, BigDecimal.TEN)).isNull();
        assertThat(LegacyFlatInterest.resolve(BigDecimal.TEN, null, 12, BigDecimal.TEN)).isNull();
        assertThat(LegacyFlatInterest.resolve(BigDecimal.TEN, BigDecimal.TEN, null, BigDecimal.TEN)).isNull();
        assertThat(LegacyFlatInterest.resolve(BigDecimal.TEN, BigDecimal.TEN, 12, null)).isNull();
        assertThat(LegacyFlatInterest.resolve(BigDecimal.TEN, BigDecimal.TEN, 0, BigDecimal.TEN)).isNull();
    }
}
