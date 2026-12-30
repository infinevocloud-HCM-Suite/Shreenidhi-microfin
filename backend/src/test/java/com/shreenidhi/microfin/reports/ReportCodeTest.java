package com.shreenidhi.microfin.reports;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.shreenidhi.microfin.common.error.RuleViolationException;
import org.junit.jupiter.api.Test;

/** Unit tests for ReportCode parsing rules (T-55 U3). */
class ReportCodeTest {

    @Test // T-55 U3
    void periodDueIsParseableButNotSchedulable() {
        assertThat(ReportCode.parseAny("period_due")).isEqualTo(ReportCode.PERIOD_DUE);
        assertThat(ReportCode.parseAny("PERIOD_DUE")).isEqualTo(ReportCode.PERIOD_DUE);
        assertThat(ReportCode.PERIOD_DUE.isSchedulable()).isFalse();
        assertThat(ReportCode.PERIOD_DUE.fileSlug()).isEqualTo("period-due");

        assertThatThrownBy(() -> ReportCode.parseSchedulable("PERIOD_DUE"))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("VALIDATION_FAILED");
    }
}
