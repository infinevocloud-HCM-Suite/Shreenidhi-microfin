package com.shreenidhi.microfin.core.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.shreenidhi.microfin.common.error.FieldValidationException;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link SessionSettingsValidator} range checks (T-04 §11 U6). */
class SessionSettingsValidatorTest {

    private final SessionSettingsValidator validator = new SessionSettingsValidator();

    @Test
    void validatesSessionSettingBounds() {
        assertThatCode(() -> validator.validate(SessionSettings.KEY_IDLE_OFFICE, "30")).doesNotThrowAnyException();
        assertThatCode(() -> validator.validate(SessionSettings.KEY_IDLE_APP, "720")).doesNotThrowAnyException();
        assertThatCode(() -> validator.validate(SessionSettings.KEY_MAX_HOURS, "12")).doesNotThrowAnyException();
        assertThatCode(() -> validator.validate(SessionSettings.KEY_MAX_ACTIVE, "2")).doesNotThrowAnyException();
        assertThatCode(() -> validator.validate("cash.limit_per_agent", "0.00")).doesNotThrowAnyException();

        for (String[] invalid : new String[][] {
            {SessionSettings.KEY_IDLE_OFFICE, "4"},
            {SessionSettings.KEY_IDLE_OFFICE, "241"},
            {SessionSettings.KEY_IDLE_APP, "29"},
            {SessionSettings.KEY_IDLE_APP, "1441"},
            {SessionSettings.KEY_MAX_HOURS, "0"},
            {SessionSettings.KEY_MAX_HOURS, "25"},
            {SessionSettings.KEY_MAX_ACTIVE, "0"},
            {SessionSettings.KEY_MAX_ACTIVE, "6"}
        }) {
            assertThatThrownBy(() -> validator.validate(invalid[0], invalid[1]))
                .isInstanceOf(FieldValidationException.class)
                .satisfies(ex -> assertThat(((FieldValidationException) ex).getCode()).isEqualTo("VALIDATION_FAILED"));
        }
    }
}
