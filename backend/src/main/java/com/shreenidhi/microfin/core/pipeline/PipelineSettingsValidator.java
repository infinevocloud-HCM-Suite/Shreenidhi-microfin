package com.shreenidhi.microfin.core.pipeline;

import com.shreenidhi.microfin.common.error.FieldValidationError;
import com.shreenidhi.microfin.common.error.FieldValidationException;
import com.shreenidhi.microfin.core.settings.AppSettingValidator;
import java.util.List;
import org.springframework.stereotype.Component;

/** Enforces allowed bounds on {@code pipeline.*} keys updated through {@code AppSettings} (T-52 rule 9). */
@Component
public class PipelineSettingsValidator implements AppSettingValidator {

    @Override
    public void validate(String key, String normalizedValue) {
        if (PipelineSettings.KEY_TELE_MAX_ATTEMPTS.equals(key)) {
            long parsed = Long.parseLong(normalizedValue);
            if (parsed < 1) {
                throw new FieldValidationException(List.of(new FieldValidationError(
                    "value",
                    "INVALID_SETTING",
                    key + " must be at least 1"
                )));
            }
        }
    }
}
