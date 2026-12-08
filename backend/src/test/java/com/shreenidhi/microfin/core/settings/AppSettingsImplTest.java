package com.shreenidhi.microfin.core.settings;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.core.settings.domain.ValueType;
import org.junit.jupiter.api.Test;

class AppSettingsImplTest {

    @Test // U5
    void validatesAndNormalizesTypedSettings() {
        assertThat(AppSettingsImpl.validateAndNormalize(ValueType.INT, false, "12")).isEqualTo("12");
        assertThatThrownBy(() -> AppSettingsImpl.validateAndNormalize(ValueType.INT, false, "1.5"))
            .isInstanceOf(RuleViolationException.class)
            .extracting(ex -> ((RuleViolationException) ex).getCode())
            .isEqualTo("INVALID_VALUE");

        assertThat(AppSettingsImpl.validateAndNormalize(ValueType.BOOL, false, "true")).isEqualTo("true");
        assertThatThrownBy(() -> AppSettingsImpl.validateAndNormalize(ValueType.BOOL, false, "yes"))
            .isInstanceOf(RuleViolationException.class)
            .extracting(ex -> ((RuleViolationException) ex).getCode())
            .isEqualTo("INVALID_VALUE");

        assertThat(AppSettingsImpl.validateAndNormalize(ValueType.DATE, true, "")).isNull();
        assertThat(AppSettingsImpl.validateAndNormalize(ValueType.DATE, true, "2026-12-01"))
            .isEqualTo("2026-12-01");
        assertThatThrownBy(() -> AppSettingsImpl.validateAndNormalize(ValueType.DATE, false, ""))
            .isInstanceOf(RuleViolationException.class)
            .extracting(ex -> ((RuleViolationException) ex).getCode())
            .isEqualTo("INVALID_VALUE");

        assertThat(AppSettingsImpl.validateAndNormalize(ValueType.DECIMAL, false, "5000.00"))
            .isEqualTo("5000.00");
        assertThatThrownBy(() -> AppSettingsImpl.validateAndNormalize(ValueType.DECIMAL, false, "abc"))
            .isInstanceOf(RuleViolationException.class);
    }
}
