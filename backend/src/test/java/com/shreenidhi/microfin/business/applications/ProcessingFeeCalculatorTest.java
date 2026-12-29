package com.shreenidhi.microfin.business.applications;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link ProcessingFeeCalculator} (T-35 spec §11 U1). */
class ProcessingFeeCalculatorTest {

    @Test
    void calculatesFeeAndGstWithHalfUpRounding() {
        var result = ProcessingFeeCalculator.calculate(
            new BigDecimal("100000.00"),
            new BigDecimal("3.0000"),
            new BigDecimal("18.0000")
        );
        assertThat(result.feeAmount()).isEqualByComparingTo("3000.00");
        assertThat(result.gstAmount()).isEqualByComparingTo("540.00");
        assertThat(result.totalDue()).isEqualByComparingTo("3540.00");
    }

    @Test
    void roundsOddAmountsHalfUpToTwoDecimals() {
        var result = ProcessingFeeCalculator.calculate(
            new BigDecimal("12345.00"),
            new BigDecimal("1.2500"),
            new BigDecimal("18.0000")
        );
        // 12345 * 1.25 / 100 = 154.3125 -> 154.31
        // 154.31 * 18 / 100 = 27.7758 -> 27.78
        assertThat(result.feeAmount()).isEqualByComparingTo("154.31");
        assertThat(result.gstAmount()).isEqualByComparingTo("27.78");
        assertThat(result.totalDue()).isEqualByComparingTo("182.09");
    }

    @Test
    void zeroGstWhenGstPercentIsNullOrZero() {
        var result = ProcessingFeeCalculator.calculate(
            new BigDecimal("50000.00"),
            new BigDecimal("2.5000"),
            null
        );
        assertThat(result.feeAmount()).isEqualByComparingTo("1250.00");
        assertThat(result.gstAmount()).isEqualByComparingTo("0.00");
        assertThat(result.totalDue()).isEqualByComparingTo("1250.00");
    }
}
