package com.shreenidhi.microfin.ledger.schedule;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.shreenidhi.microfin.ledger.domain.RateBasis;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

/** Unit tests U1–U3 for {@link InterestCalculator}. */
class InterestCalculatorTest {

    @Test // U1
    void monthlyFlat() {
        InterestResult result = InterestCalculator.flat(
            new BigDecimal("100000"),
            new BigDecimal("1.5"),
            RateBasis.MONTHLY,
            12
        );

        assertThat(result.monthlyRate()).isEqualByComparingTo("1.50000000");
        assertThat(result.monthlyRate().scale()).isEqualTo(8);
        assertThat(result.totalInterest()).isEqualByComparingTo("18000.00");
        assertThat(result.totalReceivable()).isEqualByComparingTo("118000.00");
    }

    @Test // U2
    void annualDividesBy12AtScale8() {
        InterestResult exactAnnual = InterestCalculator.flat(
            new BigDecimal("100000"),
            new BigDecimal("18"),
            RateBasis.ANNUAL,
            12
        );
        assertThat(exactAnnual.monthlyRate()).isEqualByComparingTo("1.50000000");
        assertThat(exactAnnual.monthlyRate().scale()).isEqualTo(8);
        assertThat(exactAnnual.totalInterest()).isEqualByComparingTo("18000.00");

        InterestResult repeatingAnnual = InterestCalculator.flat(
            new BigDecimal("50000"),
            new BigDecimal("14"),
            RateBasis.ANNUAL,
            10
        );
        assertThat(repeatingAnnual.monthlyRate()).isEqualByComparingTo("1.16666667");
        assertThat(repeatingAnnual.monthlyRate().scale()).isEqualTo(8);
        assertThat(repeatingAnnual.totalInterest()).isEqualByComparingTo("5833.33");
        assertThat(repeatingAnnual.totalReceivable()).isEqualByComparingTo("55833.33");
    }

    @Test // U3
    void rejectsNonPositive() {
        assertThatThrownBy(() -> InterestCalculator.flat(
            BigDecimal.ZERO, new BigDecimal("1.5"), RateBasis.MONTHLY, 12))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> InterestCalculator.flat(
            new BigDecimal("10000"), BigDecimal.ZERO, RateBasis.MONTHLY, 12))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> InterestCalculator.flat(
            new BigDecimal("10000"), new BigDecimal("1.5"), RateBasis.MONTHLY, 0))
            .isInstanceOf(IllegalArgumentException.class);
    }
}

