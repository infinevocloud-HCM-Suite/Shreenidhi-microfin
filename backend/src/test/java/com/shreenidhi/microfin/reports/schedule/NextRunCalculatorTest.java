package com.shreenidhi.microfin.reports.schedule;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.time.LocalTime;
import org.junit.jupiter.api.Test;

/** Unit tests for IST next-slot computation across DAILY, WEEKLY, and MONTHLY cadences (T-26 U2). */
class NextRunCalculatorTest {

    @Test
    void dailyBeforeAndAtOrAfterRunTime() {
        LocalTime at09 = LocalTime.of(9, 0);
        assertThat(NextRunCalculator.nextRunAfter(
            ScheduleFrequency.DAILY, at09, null, null, LocalDateTime.of(2026, 12, 24, 8, 59)))
            .isEqualTo(LocalDateTime.of(2026, 12, 24, 9, 0));

        assertThat(NextRunCalculator.nextRunAfter(
            ScheduleFrequency.DAILY, at09, null, null, LocalDateTime.of(2026, 12, 24, 9, 0)))
            .isEqualTo(LocalDateTime.of(2026, 12, 25, 9, 0));
    }

    @Test
    void weeklyRollsOverToNextMatchingWeekday() {
        // 2026-12-24 is Thursday
        LocalTime at18 = LocalTime.of(18, 0);
        assertThat(NextRunCalculator.nextRunAfter(
            ScheduleFrequency.WEEKLY, at18, "THU", null, LocalDateTime.of(2026, 12, 24, 17, 45)))
            .isEqualTo(LocalDateTime.of(2026, 12, 24, 18, 0));

        assertThat(NextRunCalculator.nextRunAfter(
            ScheduleFrequency.WEEKLY, at18, "THU", null, LocalDateTime.of(2026, 12, 24, 18, 0)))
            .isEqualTo(LocalDateTime.of(2026, 12, 31, 18, 0));

        assertThat(NextRunCalculator.nextRunAfter(
            ScheduleFrequency.WEEKLY, at18, "MON", null, LocalDateTime.of(2026, 12, 24, 10, 0)))
            .isEqualTo(LocalDateTime.of(2026, 12, 28, 18, 0));
    }

    @Test
    void monthlyDay31ClampsTo28Or29InFebAnd30InAprAndReturnsTo31InMarAndMay() {
        LocalTime at0830 = LocalTime.of(8, 30);

        // Jan 31 after 08:30 in non-leap year 2026 -> Feb 28
        assertThat(NextRunCalculator.nextRunAfter(
            ScheduleFrequency.MONTHLY, at0830, null, 31, LocalDateTime.of(2026, 1, 31, 9, 0)))
            .isEqualTo(LocalDateTime.of(2026, 2, 28, 8, 30));

        // Feb 28 -> Mar 31
        assertThat(NextRunCalculator.nextRunAfter(
            ScheduleFrequency.MONTHLY, at0830, null, 31, LocalDateTime.of(2026, 2, 28, 9, 0)))
            .isEqualTo(LocalDateTime.of(2026, 3, 31, 8, 30));

        // Apr 30 in 2026
        assertThat(NextRunCalculator.nextRunAfter(
            ScheduleFrequency.MONTHLY, at0830, null, 31, LocalDateTime.of(2026, 4, 1, 0, 0)))
            .isEqualTo(LocalDateTime.of(2026, 4, 30, 8, 30));

        // Leap year 2028 Feb -> Feb 29
        assertThat(NextRunCalculator.nextRunAfter(
            ScheduleFrequency.MONTHLY, at0830, null, 31, LocalDateTime.of(2028, 1, 31, 10, 0)))
            .isEqualTo(LocalDateTime.of(2028, 2, 29, 8, 30));
    }
}

