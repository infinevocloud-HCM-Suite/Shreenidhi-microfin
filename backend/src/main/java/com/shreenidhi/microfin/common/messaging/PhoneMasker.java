package com.shreenidhi.microfin.common.messaging;

import java.util.Optional;
import java.util.regex.Pattern;

/** Normalises and masks Indian mobile numbers so raw phone numbers never leak into logs or read DTOs. */
public final class PhoneMasker {

    private static final Pattern STRIP_CHARS = Pattern.compile("[\\s\\-()+]");
    private static final Pattern NORMALIZE_STRIP_CHARS = Pattern.compile("[\\s\\-()]");
    private static final Pattern INDIAN_MOBILE = Pattern.compile("^[6-9]\\d{9}$");
    private static final String MASK_PREFIX = "******";

    private PhoneMasker() {
    }

    /**
     * Normalises an Indian mobile number to {@code +91XXXXXXXXXX}, or returns empty when invalid.
     * Strips spaces, hyphens, parentheses, a single leading {@code +}, and leading {@code 91} (12 digits)
     * or {@code 0} (11 digits).
     */
    public static Optional<String> normalizeIndianMobile(String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        String digits = NORMALIZE_STRIP_CHARS.matcher(raw.trim()).replaceAll("");
        if (digits.startsWith("+")) {
            digits = digits.substring(1);
        }
        if (digits.length() == 12 && digits.startsWith("91")) {
            digits = digits.substring(2);
        } else if (digits.length() == 11 && digits.startsWith("0")) {
            digits = digits.substring(1);
        }
        if (!INDIAN_MOBILE.matcher(digits).matches()) {
            return Optional.empty();
        }
        return Optional.of("+91" + digits);
    }

    /** Returns {@code ******XXXX} keeping only the last 4 digits of the supplied phone string. */
    public static String mask(String phone) {
        if (phone == null || phone.isBlank()) {
            return MASK_PREFIX;
        }
        String digits = STRIP_CHARS.matcher(phone.trim()).replaceAll("");
        if (digits.length() <= 4) {
            return MASK_PREFIX + digits;
        }
        return MASK_PREFIX + digits.substring(digits.length() - 4);
    }
}
