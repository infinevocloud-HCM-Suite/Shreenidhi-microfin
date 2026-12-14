package com.shreenidhi.microfin.core.masters;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.FieldValidationError;
import com.shreenidhi.microfin.common.error.FieldValidationException;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/** Pure normalisation and domain rules for states, regions, and branches (T-23 rules 2, 3, 10–12). */
public final class LocationRules {

    private static final Pattern CODE_PATTERN = Pattern.compile("^[A-Z][A-Z0-9]{1,9}$");
    private static final Pattern PHONE_PATTERN = Pattern.compile("^[6-9][0-9]{9}$");
    private static final Pattern PREFIX_PATTERN = Pattern.compile("^[A-Z0-9]{1,10}$");
    private static final int NAME_MIN = 2;
    private static final int NAME_MAX = 80;
    private static final int ADDRESS_MAX = 255;

    private LocationRules() {
    }

    /** Trims, upper-cases, and validates {@code ^[A-Z][A-Z0-9]{1,9}$}. */
    public static String normaliseCode(String raw) {
        if (raw == null) {
            throw singleError("code", "REQUIRED", "Code is required");
        }
        String code = raw.trim().toUpperCase(Locale.ROOT);
        if (code.isEmpty()) {
            throw singleError("code", "REQUIRED", "Code is required");
        }
        if (!CODE_PATTERN.matcher(code).matches()) {
            throw singleError(
                "code",
                "INVALID_FORMAT",
                "Code must be 2 to 10 characters, start with A-Z, and contain only A-Z or 0-9");
        }
        return code;
    }

    /** Trims, collapses inner whitespace, and validates length 2–80. */
    public static String normaliseName(String raw) {
        if (raw == null) {
            throw singleError("name", "REQUIRED", "Name is required");
        }
        String name = raw.trim().replaceAll("\\s+", " ");
        if (name.isEmpty()) {
            throw singleError("name", "REQUIRED", "Name is required");
        }
        if (name.length() < NAME_MIN || name.length() > NAME_MAX) {
            throw singleError("name", "SIZE", "Name must be between 2 and 80 characters");
        }
        return name;
    }

    /** Trims an optional address, returning {@code null} when blank and validating max 255 characters. */
    public static String normaliseAddress(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > ADDRESS_MAX) {
            throw singleError("address", "SIZE", "Address must be at most 255 characters");
        }
        return trimmed;
    }

    /** Strips whitespace from an optional phone number and validates 10 digits starting 6–9. */
    public static String normalisePhone(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        String compact = trimmed.replaceAll("\\s+", "");
        if (!PHONE_PATTERN.matcher(compact).matches()) {
            throw singleError("phone", "INVALID_FORMAT", "Phone must be a 10-digit number starting 6-9");
        }
        return compact;
    }

    /** Trims and upper-cases an optional receipt prefix, returning {@code null} when blank. */
    public static String normalisePrefix(String raw) {
        if (raw == null) {
            return null;
        }
        String prefix = raw.trim().toUpperCase(Locale.ROOT);
        if (prefix.isEmpty()) {
            return null;
        }
        if (!PREFIX_PATTERN.matcher(prefix).matches()) {
            throw singleError(
                "receiptPrefix",
                "INVALID_FORMAT",
                "Receipt prefix must be 1 to 10 characters of A-Z or 0-9");
        }
        return prefix;
    }

    /** Returns loan types removed when changing a branch from {@code from} to {@code to}. */
    public static List<LoanType> removedTypes(RoleLoanType from, RoleLoanType to) {
        if (from == null || to == null || from == to) {
            return List.of();
        }
        return switch (from) {
            case BOTH -> switch (to) {
                case BUSINESS -> List.of(LoanType.GROUP);
                case GROUP -> List.of(LoanType.BUSINESS);
                case BOTH -> List.of();
            };
            case BUSINESS -> to == RoleLoanType.GROUP ? List.of(LoanType.BUSINESS) : List.of();
            case GROUP -> to == RoleLoanType.BUSINESS ? List.of(LoanType.GROUP) : List.of();
        };
    }

    /** Evaluates a field normaliser and appends any {@link FieldValidationException} errors to {@code sink}. */
    public static String collect(Supplier<String> normaliser, List<FieldValidationError> sink) {
        try {
            return normaliser.get();
        } catch (FieldValidationException ex) {
            sink.addAll(ex.getErrors());
            return null;
        }
    }

    private static FieldValidationException singleError(String field, String code, String message) {
        return new FieldValidationException(List.of(new FieldValidationError(field, code, message)));
    }
}
