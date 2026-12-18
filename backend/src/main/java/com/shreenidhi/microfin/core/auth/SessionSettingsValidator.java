package com.shreenidhi.microfin.core.auth;

import com.shreenidhi.microfin.common.error.FieldValidationError;
import com.shreenidhi.microfin.common.error.FieldValidationException;
import com.shreenidhi.microfin.core.settings.AppSettingValidator;
import java.util.List;
import org.springframework.stereotype.Component;

/** Enforces allowed numeric bounds on {@code session.*} keys updated through {@code AppSettings} (T-04 rule 16). */
@Component
public class SessionSettingsValidator implements AppSettingValidator {

    @Override
    public void validate(String key, String normalizedValue) {
        switch (key) {
            case SessionSettings.KEY_IDLE_OFFICE -> checkRange(key, normalizedValue, 5, 240);
            case SessionSettings.KEY_IDLE_APP -> checkRange(key, normalizedValue, 30, 1440);
            case SessionSettings.KEY_MAX_HOURS -> checkRange(key, normalizedValue, 1, 24);
            case SessionSettings.KEY_MAX_ACTIVE -> checkRange(key, normalizedValue, 1, 5);
            default -> {
                // Other keys validated by their own owning modules.
            }
        }
    }

    private static void checkRange(String key, String raw, long min, long max) {
        long parsed = Long.parseLong(raw);
        if (parsed < min || parsed > max) {
            throw new FieldValidationException(List.of(new FieldValidationError(
                "value",
                "INVALID_SETTING",
                key + " must be between " + min + " and " + max
            )));
        }
    }
}
