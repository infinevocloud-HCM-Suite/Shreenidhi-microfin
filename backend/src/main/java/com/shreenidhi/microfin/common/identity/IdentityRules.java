package com.shreenidhi.microfin.common.identity;

import java.time.LocalDate;
import java.time.Period;
import java.util.Locale;
import java.util.regex.Pattern;

/** Pure server-side normalization and validation for customer/member/guarantor identity fields. */
public final class IdentityRules {

    private static final Pattern AADHAAR_PATTERN = Pattern.compile("^[2-9][0-9]{11}$");
    private static final Pattern PHONE_PATTERN = Pattern.compile("^[6-9][0-9]{9}$");
    private static final Pattern PAN_PATTERN = Pattern.compile("^[A-Z]{5}[0-9]{4}[A-Z]$");
    private static final Pattern PINCODE_PATTERN = Pattern.compile("^[1-9][0-9]{5}$");
    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");

    private IdentityRules() {
    }

    public static String normalizeAadhaar(String raw) {
        if (raw == null) {
            return null;
        }
        String cleaned = raw.replaceAll("[\\s-]+", "");
        return cleaned.isEmpty() ? null : cleaned;
    }

    public static boolean isValidAadhaar(String normalized) {
        return normalized != null
            && AADHAAR_PATTERN.matcher(normalized).matches()
            && Verhoeff.isValid(normalized);
    }

    public static String normalizePhone(String raw) {
        if (raw == null) {
            return null;
        }
        String cleaned = raw.replaceAll("[\\s.\\-()+]+", "");
        if (cleaned.length() == 12 && cleaned.startsWith("91")) {
            cleaned = cleaned.substring(2);
        } else if (cleaned.length() == 11 && cleaned.startsWith("0")) {
            cleaned = cleaned.substring(1);
        }
        return cleaned.isEmpty() ? null : cleaned;
    }

    public static boolean isValidPhone(String normalized) {
        return normalized != null && PHONE_PATTERN.matcher(normalized).matches();
    }

    public static String normalizePan(String raw) {
        if (raw == null) {
            return null;
        }
        String cleaned = raw.trim().toUpperCase(Locale.ROOT);
        return cleaned.isEmpty() ? null : cleaned;
    }

    public static boolean isValidPan(String normalized) {
        return normalized != null && PAN_PATTERN.matcher(normalized).matches();
    }

    public static String normalizePincode(String raw) {
        if (raw == null) {
            return null;
        }
        String cleaned = raw.replaceAll("\\s+", "");
        return cleaned.isEmpty() ? null : cleaned;
    }

    public static boolean isValidPincode(String normalized) {
        return normalized != null && PINCODE_PATTERN.matcher(normalized).matches();
    }

    public static String normalizeEmail(String raw) {
        if (raw == null) {
            return null;
        }
        String cleaned = raw.trim().toLowerCase(Locale.ROOT);
        return cleaned.isEmpty() ? null : cleaned;
    }

    public static boolean isValidEmail(String normalized) {
        return normalized != null
            && normalized.length() <= 254
            && EMAIL_PATTERN.matcher(normalized).matches();
    }

    public static int ageOn(LocalDate dob, LocalDate on) {
        return Period.between(dob, on).getYears();
    }
}
