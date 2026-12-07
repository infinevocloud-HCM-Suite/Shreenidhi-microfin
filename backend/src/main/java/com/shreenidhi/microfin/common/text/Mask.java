package com.shreenidhi.microfin.common.text;

/** Masks sensitive identifiers while keeping only the trailing four characters. */
public final class Mask {

    private Mask() {
    }

    /** Masks an Aadhaar number as {@code •••• •••• 9012}; same output as {@link #last4}, as legacy MaskUtil. */
    public static String aadhaar(String value) {
        return last4(value);
    }

    /** Masks a PAN keeping the last 4 characters. */
    public static String pan(String value) {
        return last4(value);
    }

    /** Masks a phone number keeping the last 4 digits. */
    public static String phone(String value) {
        return last4(value);
    }

    /**
     * Masks any identifier keeping the last 4 characters; a 12-digit value is grouped {@code •••• •••• 9012}
     * (legacy {@code MaskUtil.last4}). Returns null for null, blank, masked, or <= 4 chars.
     */
    public static String last4(String value) {
        String cleaned = clean(value);
        if (cleaned == null) {
            return null;
        }
        String tail = cleaned.substring(cleaned.length() - 4);
        if (cleaned.length() == 12 && cleaned.chars().allMatch(Character::isDigit)) {
            return "•••• •••• " + tail;
        }
        return "•".repeat(cleaned.length() - 4) + tail;
    }

    private static String clean(String value) {
        if (value == null) {
            return null;
        }
        String cleaned = value.replaceAll("[\\s-]+", "");
        if (cleaned.length() <= 4 || cleaned.indexOf('•') >= 0) {
            return null;
        }
        return cleaned;
    }
}

