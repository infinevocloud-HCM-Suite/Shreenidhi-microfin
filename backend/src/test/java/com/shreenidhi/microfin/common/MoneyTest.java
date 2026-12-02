package com.shreenidhi.microfin.common;

import static org.assertj.core.api.Assertions.assertThat;

import com.shreenidhi.microfin.common.money.Money;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class MoneyTest {

    @Test
    void roundsHalfUpToTwoPlaces() {
        assertThat(Money.scale(new BigDecimal("10.005"))).isEqualByComparingTo("10.01");
        assertThat(Money.scale(new BigDecimal("10.004"))).isEqualByComparingTo("10.00");
        assertThat(Money.of("7").scale()).isEqualTo(2);
    }

    @Test
    void interestBasisIs360Days() {
        assertThat(Money.DAYS_IN_YEAR).isEqualTo(360);
        assertThat(Money.DAYS_IN_MONTH).isEqualTo(30);
    }
}
