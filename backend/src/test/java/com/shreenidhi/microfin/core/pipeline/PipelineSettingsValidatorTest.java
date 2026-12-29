package com.shreenidhi.microfin.core.pipeline;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.shreenidhi.microfin.common.error.FieldValidationException;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link PipelineSettingsValidator} (T-52 U4). */
class PipelineSettingsValidatorTest {

    private final PipelineSettingsValidator validator = new PipelineSettingsValidator();

    @Test // U4
    void validatesTeleMaxAttemptsAndIgnoresOtherKeys() {
        assertThatThrownBy(() -> validator.validate(PipelineSettings.KEY_TELE_MAX_ATTEMPTS, "0"))
            .isInstanceOf(FieldValidationException.class)
            .satisfies(ex -> assertThat(((FieldValidationException) ex).getErrors().get(0).code())
                .isEqualTo("INVALID_SETTING"));

        assertThatCode(() -> validator.validate(PipelineSettings.KEY_TELE_MAX_ATTEMPTS, "1"))
            .doesNotThrowAnyException();
        assertThatCode(() -> validator.validate(PipelineSettings.KEY_TELE_MAX_ATTEMPTS, "3"))
            .doesNotThrowAnyException();
        assertThatCode(() -> validator.validate("other.setting.key", "0"))
            .doesNotThrowAnyException();
    }
}
