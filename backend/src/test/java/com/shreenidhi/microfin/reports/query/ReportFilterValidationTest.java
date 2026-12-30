package com.shreenidhi.microfin.reports.query;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.shreenidhi.microfin.common.error.RuleViolationException;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

/** Unit tests for report filter validation rules and defaults (T-26 U1). */
class ReportFilterValidationTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 24);

    @Test
    void loanReportRangeRejectsNullInvertedFutureAndOver366Days() {
        assertThatThrownBy(() -> ReportFilterValidator.validateLoanReportRange(null, TODAY, TODAY))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("INVALID_FILTER");

        assertThatThrownBy(() -> ReportFilterValidator.validateLoanReportRange(TODAY, TODAY.minusDays(1), TODAY))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("INVALID_FILTER");

        assertThatThrownBy(() -> ReportFilterValidator.validateLoanReportRange(TODAY, TODAY.plusDays(1), TODAY))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("INVALID_FILTER");

        assertThatThrownBy(() -> ReportFilterValidator.validateLoanReportRange(TODAY.minusDays(366), TODAY, TODAY))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("INVALID_FILTER");

        var valid = ReportFilterValidator.validateLoanReportRange(TODAY.minusDays(365), TODAY, TODAY);
        assertThat(valid.from()).isEqualTo(TODAY.minusDays(365));
        assertThat(valid.to()).isEqualTo(TODAY);
    }

    @Test
    void efficiencyRangeDefaultsToMonthToDateAndRejectsBadBounds() {
        var defaulted = ReportFilterValidator.validateEfficiencyRange(null, null, TODAY);
        assertThat(defaulted.from()).isEqualTo(LocalDate.of(2026, 12, 1));
        assertThat(defaulted.to()).isEqualTo(TODAY);

        assertThatThrownBy(() -> ReportFilterValidator.validateEfficiencyRange(TODAY.minusDays(5), TODAY.plusDays(1), TODAY))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("INVALID_FILTER");
    }

    @Test // T-22 U1
    void dashboardPeriodDefaultsBothNullToTodayAndRejectsOneNullBadBoundsOrOver366Days() {
        var defaulted = ReportFilterValidator.validatePeriod(null, null, TODAY);
        assertThat(defaulted.from()).isEqualTo(TODAY);
        assertThat(defaulted.to()).isEqualTo(TODAY);

        assertThatThrownBy(() -> ReportFilterValidator.validatePeriod(TODAY, null, TODAY))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("VALIDATION_FAILED");

        assertThatThrownBy(() -> ReportFilterValidator.validatePeriod(null, TODAY, TODAY))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("VALIDATION_FAILED");

        assertThatThrownBy(() -> ReportFilterValidator.validatePeriod(TODAY, TODAY.minusDays(1), TODAY))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("VALIDATION_FAILED");

        assertThatThrownBy(() -> ReportFilterValidator.validatePeriod(TODAY, TODAY.plusDays(1), TODAY))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("VALIDATION_FAILED");

        var maxOk = ReportFilterValidator.validatePeriod(TODAY.minusDays(365), TODAY, TODAY);
        assertThat(maxOk.from()).isEqualTo(TODAY.minusDays(365));
        assertThat(maxOk.to()).isEqualTo(TODAY);

        assertThatThrownBy(() -> ReportFilterValidator.validatePeriod(TODAY.minusDays(366), TODAY, TODAY))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("VALIDATION_FAILED");
    }

    @Test
    void asOfDefaultsToTodayAndRejectsFuture() {
        assertThat(ReportFilterValidator.validateAsOf(null, TODAY)).isEqualTo(TODAY);

        assertThatThrownBy(() -> ReportFilterValidator.validateAsOf(TODAY.plusDays(1), TODAY))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("INVALID_FILTER");
    }

    @Test
    void overdueBoundsDefaultMin1AndRejectInvalidMinMaxAndAmount() {
        var defaults = ReportFilterValidator.validateOverdueBounds(null, null, null);
        assertThat(defaults.minDaysOverdue()).isEqualTo(1);
        assertThat(defaults.maxDaysOverdue()).isNull();

        assertThatThrownBy(() -> ReportFilterValidator.validateOverdueBounds(0, 10, null))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("INVALID_FILTER");

        assertThatThrownBy(() -> ReportFilterValidator.validateOverdueBounds(10, 5, null))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("INVALID_FILTER");

        assertThatThrownBy(() -> ReportFilterValidator.validateOverdueBounds(1, 30, new BigDecimal("-1.00")))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("INVALID_FILTER");
    }

    @Test
    void searchAndPagingValidateBounds() {
        assertThat(ReportFilterValidator.normalizeSearch("  ")).isNull();
        assertThat(ReportFilterValidator.normalizeSearch(" ab ")).isEqualTo("ab");

        assertThatThrownBy(() -> ReportFilterValidator.normalizeSearch("a"))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("INVALID_FILTER");

        assertThatThrownBy(() -> ReportFilterValidator.validatePage(-1, 20))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("INVALID_FILTER");

        assertThatThrownBy(() -> ReportFilterValidator.validatePage(0, 101))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("INVALID_FILTER");
    }

    @Test // T-55 U1
    void periodDueRangeDefaultsAllowsFutureAndRejectsInvalidBounds() {
        var defaulted = ReportFilterValidator.validatePeriodDueRange(null, null, TODAY);
        assertThat(defaulted.from()).isEqualTo(TODAY);
        assertThat(defaulted.to()).isEqualTo(TODAY.plusDays(6));

        var future = ReportFilterValidator.validatePeriodDueRange(TODAY.plusDays(10), TODAY.plusDays(40), TODAY);
        assertThat(future.from()).isEqualTo(TODAY.plusDays(10));
        assertThat(future.to()).isEqualTo(TODAY.plusDays(40));

        var maxSpan = ReportFilterValidator.validatePeriodDueRange(TODAY, TODAY.plusDays(365), TODAY);
        assertThat(maxSpan.from()).isEqualTo(TODAY);
        assertThat(maxSpan.to()).isEqualTo(TODAY.plusDays(365));

        assertThatThrownBy(() -> ReportFilterValidator.validatePeriodDueRange(TODAY.plusDays(5), TODAY, TODAY))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("INVALID_FILTER");

        assertThatThrownBy(() -> ReportFilterValidator.validatePeriodDueRange(TODAY, TODAY.plusDays(366), TODAY))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("INVALID_FILTER");
    }

    @Test // T-55 U2
    void periodDueStatusDefaultsToAllAndRejectsUnknownValues() {
        assertThat(ReportFilterValidator.parsePeriodDueStatus(null))
            .isEqualTo(ReportFilterValidator.PeriodDueStatus.ALL);
        assertThat(ReportFilterValidator.parsePeriodDueStatus("  "))
            .isEqualTo(ReportFilterValidator.PeriodDueStatus.ALL);
        assertThat(ReportFilterValidator.parsePeriodDueStatus("unpaid"))
            .isEqualTo(ReportFilterValidator.PeriodDueStatus.UNPAID);
        assertThat(ReportFilterValidator.parsePeriodDueStatus("Overdue"))
            .isEqualTo(ReportFilterValidator.PeriodDueStatus.OVERDUE);
        assertThat(ReportFilterValidator.parsePeriodDueStatus("PAID"))
            .isEqualTo(ReportFilterValidator.PeriodDueStatus.PAID);

        assertThatThrownBy(() -> ReportFilterValidator.parsePeriodDueStatus("BOGUS"))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("INVALID_FILTER");
    }
}

