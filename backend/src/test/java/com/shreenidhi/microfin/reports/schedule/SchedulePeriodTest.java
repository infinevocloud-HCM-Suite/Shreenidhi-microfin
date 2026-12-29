package com.shreenidhi.microfin.reports.schedule;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.reports.ReportCode;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

/** Unit tests for scheduled report period allowlist and date window resolution (T-26 U4). */
class SchedulePeriodTest {

    private static final LocalDate SLOT_DATE = LocalDate.of(2026, 3, 10);

    @Test
    void resolvesDateWindowsForAllSupportedPeriods() {
        assertThat(SchedulePeriod.RUN_DATE.resolveDates(SLOT_DATE))
            .isEqualTo(new SchedulePeriod.DateWindow(SLOT_DATE, SLOT_DATE));

        assertThat(SchedulePeriod.PREVIOUS_DAY.resolveDates(SLOT_DATE))
            .isEqualTo(new SchedulePeriod.DateWindow(LocalDate.of(2026, 3, 9), LocalDate.of(2026, 3, 9)));

        assertThat(SchedulePeriod.MONTH_TO_DATE.resolveDates(SLOT_DATE))
            .isEqualTo(new SchedulePeriod.DateWindow(LocalDate.of(2026, 3, 1), SLOT_DATE));

        assertThat(SchedulePeriod.PREVIOUS_MONTH.resolveDates(SLOT_DATE))
            .isEqualTo(new SchedulePeriod.DateWindow(LocalDate.of(2026, 2, 1), LocalDate.of(2026, 2, 28)));

        assertThat(SchedulePeriod.PREVIOUS_7_DAYS.resolveDates(SLOT_DATE))
            .isEqualTo(new SchedulePeriod.DateWindow(LocalDate.of(2026, 3, 4), SLOT_DATE));
    }

    @Test
    void enforcesReportAllowedPeriodsAndDefaults() {
        assertThat(SchedulePeriod.resolveFor(ReportCode.DAILY_COLLECTION, null)).isEqualTo(SchedulePeriod.RUN_DATE);
        assertThat(SchedulePeriod.resolveFor(ReportCode.LOAN_REPORT, null)).isEqualTo(SchedulePeriod.MONTH_TO_DATE);

        assertThatThrownBy(() -> SchedulePeriod.resolveFor(ReportCode.DAILY_COLLECTION, "PREVIOUS_MONTH"))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("VALIDATION_FAILED");

        assertThatThrownBy(() -> SchedulePeriod.resolveFor(ReportCode.AGENT_EFFICIENCY, "PREVIOUS_DAY"))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("VALIDATION_FAILED");
    }
}

