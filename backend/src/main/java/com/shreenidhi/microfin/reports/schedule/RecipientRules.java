package com.shreenidhi.microfin.reports.schedule;

import com.shreenidhi.microfin.common.error.RuleViolationException;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** Recipient normalization and allowlist validation for report schedules (T-26 rule 13). */
public final class RecipientRules {

    public static final int MAX_RECIPIENTS = 20;
    public static final int MAX_JOINED_LENGTH = 1000;
    public static final String SETTING_ALLOWED_DOMAINS = "report.email_allowed_domains";

    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[^@\\s]+@[a-z0-9.-]+\\.[a-z]{2,}$");

    private RecipientRules() {
    }

    /**
     * Trims, lower-cases, deduplicates, checks 1..20 recipients and {@code <= 1000} joined chars,
     * and enforces {@code report.email_allowed_domains}.
     */
    public static String normalizeAndValidate(List<String> rawRecipients, String allowedDomainsCsv) {
        if (rawRecipients == null || rawRecipients.isEmpty()) {
            throw new RuleViolationException("VALIDATION_FAILED", "At least one recipient email is required");
        }
        Set<String> normalized = new LinkedHashSet<>();
        for (String raw : rawRecipients) {
            if (raw == null || raw.isBlank()) {
                throw new RuleViolationException("VALIDATION_FAILED", "Recipient email must not be blank");
            }
            String email = raw.trim().toLowerCase(Locale.ROOT);
            if (!EMAIL_PATTERN.matcher(email).matches()) {
                throw new RuleViolationException("VALIDATION_FAILED", "Invalid recipient email: " + email);
            }
            normalized.add(email);
        }
        if (normalized.isEmpty()) {
            throw new RuleViolationException("VALIDATION_FAILED", "At least one recipient email is required");
        }
        if (normalized.size() > MAX_RECIPIENTS) {
            throw new RuleViolationException(
                "VALIDATION_FAILED",
                "At most " + MAX_RECIPIENTS + " recipients are allowed");
        }
        String joined = String.join(",", normalized);
        if (joined.length() > MAX_JOINED_LENGTH) {
            throw new RuleViolationException(
                "VALIDATION_FAILED",
                "Recipients list exceeds maximum length of " + MAX_JOINED_LENGTH + " characters");
        }

        Set<String> allowedDomains = parseAllowedDomains(allowedDomainsCsv);
        if (allowedDomains.isEmpty()) {
            throw new RuleViolationException(
                "RECIPIENT_DOMAIN_NOT_ALLOWED",
                "No allowed email domains configured in " + SETTING_ALLOWED_DOMAINS);
        }
        for (String email : normalized) {
            String domain = email.substring(email.indexOf('@') + 1);
            if (!allowedDomains.contains(domain)) {
                throw new RuleViolationException(
                    "RECIPIENT_DOMAIN_NOT_ALLOWED",
                    "Recipient domain '" + domain + "' is not in " + SETTING_ALLOWED_DOMAINS);
            }
        }
        return joined;
    }

    public static List<String> splitStored(String stored) {
        if (stored == null || stored.isBlank()) {
            return List.of();
        }
        return Arrays.stream(stored.split(","))
            .map(String::trim)
            .filter(s -> !s.isEmpty())
            .toList();
    }

    private static Set<String> parseAllowedDomains(String csv) {
        if (csv == null || csv.isBlank()) {
            return Set.of();
        }
        Set<String> domains = new LinkedHashSet<>();
        for (String token : csv.split(",")) {
            String cleaned = token.trim().toLowerCase(Locale.ROOT);
            if (!cleaned.isEmpty()) {
                domains.add(cleaned);
            }
        }
        return Set.copyOf(domains);
    }
}
