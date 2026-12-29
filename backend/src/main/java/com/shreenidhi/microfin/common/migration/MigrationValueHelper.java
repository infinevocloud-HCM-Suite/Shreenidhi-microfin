package com.shreenidhi.microfin.common.migration;

import com.shreenidhi.microfin.common.error.ConflictException;
import com.shreenidhi.microfin.common.money.Money;
import com.shreenidhi.microfin.ledger.domain.PaymentMode;
import com.shreenidhi.microfin.ledger.posting.PostingException;
import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.dao.DataAccessException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

/** Pure normalization and coercion helpers shared by business and group offline migration runners. */
public final class MigrationValueHelper {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Pattern NON_DIGITS = Pattern.compile("\\D+");
    private static final Pattern TEN_DIGIT_MOBILE = Pattern.compile("^[6-9][0-9]{9}$");
    private static final Pattern TWELVE_DIGIT_AADHAAR = Pattern.compile("^[0-9]{12}$");

    private MigrationValueHelper() {
    }

    public static Long resolveStaffId(
        String legacyCode,
        String legacyNumericId,
        Map<Long, Long> userMapByLegacyId,
        Map<String, Long> userMapByCode
    ) {
        if (legacyCode != null && !legacyCode.isBlank()) {
            String trimmed = legacyCode.trim();
            Long byCode = userMapByCode.get(trimmed);
            if (byCode != null) {
                return byCode;
            }
            Long parsed = tryParseLong(trimmed);
            if (parsed != null && userMapByLegacyId.containsKey(parsed)) {
                return userMapByLegacyId.get(parsed);
            }
        }
        if (legacyNumericId != null && !legacyNumericId.isBlank()) {
            Long parsed = tryParseLong(legacyNumericId.trim());
            if (parsed != null && userMapByLegacyId.containsKey(parsed)) {
                return userMapByLegacyId.get(parsed);
            }
        }
        return null;
    }

    public static PaymentMode normalizePaymentMode(String raw) {
        if (raw == null || raw.isBlank()) {
            return PaymentMode.CASH;
        }
        String norm = raw.trim().toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
        if (norm.contains("UPI") || norm.contains("ONLINE") || norm.contains("GPAY") || norm.contains("PHONEPE")) {
            return PaymentMode.UPI;
        }
        if (norm.contains("BANK") || norm.contains("NEFT") || norm.contains("RTGS") || norm.contains("IMPS")
            || norm.contains("TRANSFER")) {
            return PaymentMode.BANK_TRANSFER;
        }
        if (norm.contains("CHEQUE") || norm.contains("CHECK")) {
            return PaymentMode.CHEQUE;
        }
        if (norm.contains("CARD") || norm.contains("POS")) {
            return PaymentMode.BANK_TRANSFER;
        }
        return PaymentMode.CASH;
    }

    public static String resolveReceiptRef(
        PaymentMode mode,
        String rawRef,
        long id,
        Set<String> committedRefs,
        Set<String> pendingRefs
    ) {
        if (mode == PaymentMode.CASH) {
            return null;
        }
        String candidate = trimMax(rawRef, 50);
        if (candidate == null
            || committedRefs.contains(mode + "|" + candidate)
            || pendingRefs.contains(mode + "|" + candidate)) {
            candidate = "MIG-" + id;
        }
        pendingRefs.add(mode + "|" + candidate);
        return candidate;
    }

    public static String normalizePhone(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String digits = NON_DIGITS.matcher(raw).replaceAll("");
        if (digits.length() > 10) {
            digits = digits.substring(digits.length() - 10);
        }
        return TEN_DIGIT_MOBILE.matcher(digits).matches() ? digits : null;
    }

    public static String normalizeAadhaar(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String digits = NON_DIGITS.matcher(raw).replaceAll("");
        return TWELVE_DIGIT_AADHAAR.matcher(digits).matches() ? digits : null;
    }

    public static String safeErrorCode(Throwable ex) {
        if (ex instanceof MigrationSkipException mse) {
            return mse.diffCode();
        }
        if (ex instanceof PostingException pe && pe.getCode() != null) {
            return pe.getCode();
        }
        if (ex instanceof ConflictException ce && ce.getCode() != null) {
            return ce.getCode();
        }
        if (ex instanceof DataAccessException) {
            return "DB_ERROR";
        }
        return "ERR_" + ex.getClass().getSimpleName().toUpperCase(Locale.ROOT);
    }

    public static String toJson(Map<String, Object> data) {
        try {
            return JSON.writeValueAsString(data);
        } catch (JacksonException ex) {
            return "{}";
        }
    }

    public static BigDecimal asNullableBigDecimal(Object val) {
        if (val == null) {
            return null;
        }
        if (val instanceof BigDecimal bd) {
            return Money.scale(bd);
        }
        if (val instanceof Number n) {
            return Money.scale(new BigDecimal(n.toString()));
        }
        String s = String.valueOf(val).trim();
        if (s.isEmpty()) {
            return null;
        }
        try {
            return Money.scale(new BigDecimal(s));
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    public static BigDecimal asNullableRate(Object val) {
        if (val == null) {
            return null;
        }
        if (val instanceof BigDecimal bd) {
            return bd;
        }
        if (val instanceof Number n) {
            return new BigDecimal(n.toString());
        }
        String s = String.valueOf(val).trim();
        if (s.isEmpty()) {
            return null;
        }
        try {
            return new BigDecimal(s);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    public static LocalDate toLocalDate(Object val) {
        if (val == null) {
            return null;
        }
        if (val instanceof LocalDate ld) {
            return ld;
        }
        if (val instanceof Date d) {
            return d.toLocalDate();
        }
        if (val instanceof Timestamp ts) {
            return ts.toLocalDateTime().toLocalDate();
        }
        if (val instanceof LocalDateTime ldt) {
            return ldt.toLocalDate();
        }
        String s = String.valueOf(val).trim();
        if (s.length() >= 10) {
            try {
                return LocalDate.parse(s.substring(0, 10));
            } catch (RuntimeException ignored) {
                return null;
            }
        }
        return null;
    }

    public static int toBit(Object val) {
        if (val == null) {
            return 0;
        }
        if (val instanceof Boolean b) {
            return b ? 1 : 0;
        }
        if (val instanceof Number n) {
            return n.intValue() != 0 ? 1 : 0;
        }
        if (val instanceof byte[] bytes) {
            return (bytes.length > 0 && bytes[0] != 0) ? 1 : 0;
        }
        String s = String.valueOf(val).trim();
        return ("1".equals(s) || "true".equalsIgnoreCase(s)) ? 1 : 0;
    }

    public static long toLong(Object val) {
        if (val instanceof Number n) {
            return n.longValue();
        }
        return Long.parseLong(String.valueOf(val).trim());
    }

    public static Long toNullableLong(Object val) {
        if (val == null) {
            return null;
        }
        if (val instanceof Number n) {
            return n.longValue();
        }
        return tryParseLong(String.valueOf(val).trim());
    }

    public static Integer toNullableInt(Object val) {
        if (val == null) {
            return null;
        }
        if (val instanceof Number n) {
            return n.intValue();
        }
        try {
            return Integer.parseInt(String.valueOf(val).trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    public static Long tryParseLong(String s) {
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    public static String asString(Object val) {
        return val == null ? null : String.valueOf(val);
    }

    public static String trimMax(String val, int max) {
        if (val == null) {
            return null;
        }
        String trimmed = val.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        return trimmed.length() <= max ? trimmed : trimmed.substring(0, max);
    }

    public static BigDecimal firstPositive(BigDecimal... vals) {
        for (BigDecimal v : vals) {
            if (v != null && v.compareTo(BigDecimal.ZERO) > 0) {
                return v;
            }
        }
        return null;
    }

    public static LocalDate firstDate(Object... vals) {
        for (Object v : vals) {
            LocalDate d = toLocalDate(v);
            if (d != null) {
                return d;
            }
        }
        return null;
    }

    public static LocalDate maxDate(LocalDate a, LocalDate b) {
        return b.isAfter(a) ? b : a;
    }
}
