package com.shreenidhi.microfin.core.numbers;

import java.time.LocalDate;
import java.time.Month;
import java.util.Objects;

/** Indian financial-year (April 1 to March 31) date helpers. */
public final class FinancialYears {

    private FinancialYears() {
    }

    /** Returns the two-digit span code (e.g. {@code "25-26"}) for {@code date}. */
    public static String fyCode(LocalDate date) {
        LocalDate start = start(date);
        int startYear = start.getYear();
        int endYear = startYear + 1;
        return String.format("%02d-%02d", Math.floorMod(startYear, 100), Math.floorMod(endYear, 100));
    }

    /** Returns the April 1 start date of the financial year containing {@code date}. */
    public static LocalDate start(LocalDate date) {
        Objects.requireNonNull(date, "date must not be null");
        int startYear = date.getMonthValue() >= Month.APRIL.getValue() ? date.getYear() : date.getYear() - 1;
        return LocalDate.of(startYear, Month.APRIL, 1);
    }

    /** Returns the March 31 end date of the financial year containing {@code date}. */
    public static LocalDate end(LocalDate date) {
        return start(date).plusYears(1).minusDays(1);
    }
}
