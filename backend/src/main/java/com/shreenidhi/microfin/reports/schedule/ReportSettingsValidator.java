package com.shreenidhi.microfin.reports.schedule;

import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.core.settings.AppSettingValidator;
import java.util.Locale;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/** Validates {@code report.*} settings updated via the Settings screen (T-26). */
@Component
public class ReportSettingsValidator implements AppSettingValidator {

    private static final Pattern DOMAIN_PATTERN = Pattern.compile("^[a-z0-9.-]+\\.[a-z]{2,}$");
    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[^@\\s]+@[a-z0-9.-]+\\.[a-z]{2,}$");

    @Override
    public void validate(String key, String normalizedValue) {
        if ("report.email_max_retries".equals(key)) {
            int retries = Integer.parseInt(normalizedValue);
            if (retries < 0 || retries > 20) {
                throw new RuleViolationException(
                    "VALIDATION_FAILED",
                    "report.email_max_retries must be between 0 and 20");
            }
        } else if ("report.email_allowed_domains".equals(key) && normalizedValue != null) {
            for (String raw : normalizedValue.split(",")) {
                String domain = raw.trim().toLowerCase(Locale.ROOT);
                if (!domain.isEmpty() && !DOMAIN_PATTERN.matcher(domain).matches()) {
                    throw new RuleViolationException(
                        "VALIDATION_FAILED",
                        "Invalid email domain: " + domain);
                }
            }
        } else if ("report.email_alert_recipients".equals(key) && normalizedValue != null) {
            for (String raw : normalizedValue.split(",")) {
                String email = raw.trim().toLowerCase(Locale.ROOT);
                if (!email.isEmpty() && !EMAIL_PATTERN.matcher(email).matches()) {
                    throw new RuleViolationException(
                        "VALIDATION_FAILED",
                        "Invalid alert recipient email: " + email);
                }
            }
        }
    }
}

