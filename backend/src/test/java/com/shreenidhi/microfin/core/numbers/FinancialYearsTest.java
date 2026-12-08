package com.shreenidhi.microfin.core.numbers;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class FinancialYearsTest {

    @Test
    void computesIndianFinancialYearCodeAroundBoundary() {
        assertThat(FinancialYears.fyCode(LocalDate.of(2026, 3, 31))).isEqualTo("25-26");
        assertThat(FinancialYears.fyCode(LocalDate.of(2026, 4, 1))).isEqualTo("26-27");
        assertThat(FinancialYears.fyCode(LocalDate.of(2029, 12, 25))).isEqualTo("29-30");
        assertThat(FinancialYears.fyCode(LocalDate.of(2000, 1, 1))).isEqualTo("99-00");
    }

    @Test
    void computesAprilToMarchBounds() {
        assertThat(FinancialYears.start(LocalDate.of(2026, 3, 31))).isEqualTo(LocalDate.of(2025, 4, 1));
        assertThat(FinancialYears.end(LocalDate.of(2026, 3, 31))).isEqualTo(LocalDate.of(2026, 3, 31));
        assertThat(FinancialYears.start(LocalDate.of(2026, 4, 1))).isEqualTo(LocalDate.of(2026, 4, 1));
        assertThat(FinancialYears.end(LocalDate.of(2026, 4, 1))).isEqualTo(LocalDate.of(2027, 3, 31));
    }
}
