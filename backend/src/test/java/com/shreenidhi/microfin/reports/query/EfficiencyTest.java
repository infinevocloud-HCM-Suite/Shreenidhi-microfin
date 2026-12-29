package com.shreenidhi.microfin.reports.query;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

/** Unit tests for efficiency percentage math (T-26 U3). */
class EfficiencyTest {

    @Test
    void nullWhenExpectedZeroOrNegative() {
        assertThat(EfficiencyCalculator.calculate(new BigDecimal("100.00"), BigDecimal.ZERO)).isNull();
        assertThat(EfficiencyCalculator.calculate(new BigDecimal("100.00"), new BigDecimal("-10.00"))).isNull();
        assertThat(EfficiencyCalculator.calculate(new BigDecimal("100.00"), null)).isNull();
    }

    @Test
    void roundsToOneDecimalAndNeverBelowZeroAndCapsAtHundred() {
        assertThat(EfficiencyCalculator.calculate(new BigDecimal("200.00"), new BigDecimal("300.00")))
            .isEqualByComparingTo("66.7");

        assertThat(EfficiencyCalculator.calculate(new BigDecimal("450.00"), new BigDecimal("300.00")))
            .isEqualByComparingTo("100.0");

        assertThat(EfficiencyCalculator.calculate(new BigDecimal("-50.00"), new BigDecimal("300.00")))
            .isEqualByComparingTo("0.0");

        assertThat(EfficiencyCalculator.calculate(BigDecimal.ZERO, new BigDecimal("300.00")))
            .isEqualByComparingTo("0.0");
    }
}

