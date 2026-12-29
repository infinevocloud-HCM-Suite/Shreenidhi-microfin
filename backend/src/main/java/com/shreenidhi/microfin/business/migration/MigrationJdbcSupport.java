package com.shreenidhi.microfin.business.migration;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import com.shreenidhi.microfin.common.error.ConflictException;
import com.shreenidhi.microfin.common.money.Money;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.ledger.domain.PaymentMode;
import com.shreenidhi.microfin.ledger.posting.PostingException;
import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * JDBC and value-normalization helpers for offline business-loan migration (T-45 Part B).
 * All logged/stored errors use coded tokens only so no legacy PII leaks (rule 3).
 */
@Component
@Profile("migration")
@RequiredArgsConstructor
class MigrationJdbcSupport {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Pattern NON_DIGITS = Pattern.compile("\\D+");
    private static final Pattern TEN_DIGIT_MOBILE = Pattern.compile("^[6-9][0-9]{9}$");
    private static final Pattern TWELVE_DIGIT_AADHAAR = Pattern.compile("^[0-9]{12}$");

    private final JdbcTemplate jdbc;

    Long startRun(String stepName, String mode) {
        jdbc.update(
            "INSERT INTO sn_legacy.migration_run (step_name, mode, started_at, status) VALUES (?, ?, NOW(3), 'RUNNING')",
            stepName, mode
        );
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    void finishRun(Long runId, String status, Map<String, Object> counts, String errorCode) {
        String countsJson = counts == null ? null : toJson(counts);
        jdbc.update(
            "UPDATE sn_legacy.migration_run SET finished_at = NOW(3), status = ?, counts_json = ?, error_summary = ? WHERE id = ?",
            status, countsJson, trimMax(errorCode, 1000), runId
        );
    }

    void recordDiff(
        Long runId,
        String loanType,
        String kind,
        String legacyKey,
        String figure,
        String legacyVal,
        String newVal,
        String diff
    ) {
        List<Map<String, Object>> dec = jdbc.queryForList(
            "SELECT chosen_source, reason FROM sn_legacy.migration_decision "
                + "WHERE loan_type = ? AND entity_kind = ? AND legacy_key = ? AND figure = ?",
            loanType, kind, legacyKey, figure
        );
        String status = dec.isEmpty() ? "OPEN" : "RESOLVED";
        String chosenSource = dec.isEmpty() ? null : asString(dec.get(0).get("chosen_source"));
        String reason = dec.isEmpty() ? null : asString(dec.get(0).get("reason"));
        jdbc.update(
            "INSERT INTO sn_legacy.migration_diff "
                + "(run_id, loan_type, entity_kind, legacy_key, figure, legacy_value, new_value, difference, status, chosen_source, reason) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
            runId, loanType, kind, trimMax(legacyKey, 64), trimMax(figure, 64),
            trimMax(legacyVal, 255), trimMax(newVal, 255), trimMax(diff, 255),
            status, chosenSource, trimMax(reason, 500)
        );
    }

    void upsertIdMap(String kind, long legacyId, String code, String schema, String table, Long targetId) {
        jdbc.update(
            "INSERT INTO sn_legacy.migration_id_map "
                + "(entity_kind, legacy_id, legacy_code, target_schema, target_table, target_id, updated_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, NOW(3)) "
                + "ON DUPLICATE KEY UPDATE legacy_code = VALUES(legacy_code), target_id = VALUES(target_id), updated_at = NOW(3)",
            kind, legacyId, trimMax(code, 64), schema, table, targetId
        );
    }

    Map<Long, Long> loadIdMap(String kind) {
        Map<Long, Long> map = new HashMap<>();
        for (Map<String, Object> row : jdbc.queryForList(
            "SELECT legacy_id, target_id FROM sn_legacy.migration_id_map WHERE entity_kind = ?", kind)) {
            map.put(toLong(row.get("legacy_id")), toLong(row.get("target_id")));
        }
        return map;
    }

    Map<String, Long> loadUserCodeMap() {
        Map<String, Long> map = new HashMap<>();
        for (Map<String, Object> row : jdbc.queryForList(
            "SELECT id, employee_code FROM sn_core.users WHERE employee_code IS NOT NULL")) {
            map.put(String.valueOf(row.get("employee_code")).trim(), toLong(row.get("id")));
        }
        return map;
    }

    Map<Long, String> loadBranchCodes() {
        Map<Long, String> map = new HashMap<>();
        for (Map<String, Object> row : jdbc.queryForList("SELECT id, code FROM sn_core.branch")) {
            map.put(toLong(row.get("id")), String.valueOf(row.get("code")));
        }
        return map;
    }

    Long findBlProductId() {
        List<Long> ids = jdbc.queryForList(
            "SELECT id FROM sn_core.loan_product WHERE code = 'BL-STD' LIMIT 1", Long.class);
        if (ids.isEmpty()) {
            throw new IllegalStateException("BL_PRODUCT_MISSING");
        }
        return ids.get(0);
    }

    boolean tableExists(String schema, String table) {
        Integer cnt = jdbc.queryForObject(
            "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = ? AND table_name = ?",
            Integer.class, schema, table);
        return cnt != null && cnt > 0;
    }

    boolean columnExists(String schema, String table, String column) {
        Integer cnt = jdbc.queryForObject(
            "SELECT COUNT(*) FROM information_schema.columns "
                + "WHERE table_schema = ? AND table_name = ? AND column_name = ?",
            Integer.class, schema, table, column);
        return cnt != null && cnt > 0;
    }

    Map<Long, List<Map<String, Object>>> groupByAppId(String sql) {
        Map<Long, List<Map<String, Object>>> out = new HashMap<>();
        for (Map<String, Object> row : jdbc.queryForList(sql)) {
            Object key = row.get("loan_application_id");
            if (key != null) {
                out.computeIfAbsent(toLong(key), k -> new java.util.ArrayList<>()).add(row);
            }
        }
        return out;
    }

    /**
     * Resolves a legacy staff reference or falls back to the system user; when legacy named someone who is not
     * in the id map, one {@code MISSING_STAFF} line is listed so the owner can decide (rule 9).
     */
    Long resolveStaffOrList(
        Long runId,
        String legacyKey,
        String figure,
        String legacyCode,
        String legacyNumericId,
        Map<Long, Long> userMapByLegacyId,
        Map<String, Long> userMapByCode
    ) {
        Long resolved = resolveStaffId(legacyCode, legacyNumericId, userMapByLegacyId, userMapByCode);
        if (resolved != null) {
            return resolved;
        }
        boolean legacyHadValue = (legacyCode != null && !legacyCode.isBlank())
            || (legacyNumericId != null && !legacyNumericId.isBlank());
        if (legacyHadValue) {
            recordDiff(runId, "BUSINESS", "STAFF_UNMAPPED", legacyKey, figure, "UNMAPPED", "SYSTEM_USER", "MISSING_STAFF");
        }
        return SystemUser.ID;
    }

    static Long resolveStaffId(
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

    static PaymentMode normalizePaymentMode(String raw) {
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

    static String normalizePhone(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String digits = NON_DIGITS.matcher(raw).replaceAll("");
        if (digits.length() > 10) {
            digits = digits.substring(digits.length() - 10);
        }
        return TEN_DIGIT_MOBILE.matcher(digits).matches() ? digits : null;
    }

    static String normalizeAadhaar(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String digits = NON_DIGITS.matcher(raw).replaceAll("");
        return TWELVE_DIGIT_AADHAAR.matcher(digits).matches() ? digits : null;
    }

    static String safeErrorCode(Throwable ex) {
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

    static String toJson(Map<String, Object> data) {
        try {
            return JSON.writeValueAsString(data);
        } catch (JacksonException ex) {
            return "{}";
        }
    }

    static BigDecimal asNullableBigDecimal(Object val) {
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

    static BigDecimal asNullableRate(Object val) {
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

    static LocalDate toLocalDate(Object val) {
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

    static int toBit(Object val) {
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

    static long toLong(Object val) {
        if (val instanceof Number n) {
            return n.longValue();
        }
        return Long.parseLong(String.valueOf(val).trim());
    }

    static Integer toNullableInt(Object val) {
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

    static Long tryParseLong(String s) {
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    static String asString(Object val) {
        return val == null ? null : String.valueOf(val);
    }

    static String trimMax(String val, int max) {
        if (val == null) {
            return null;
        }
        String trimmed = val.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        return trimmed.length() <= max ? trimmed : trimmed.substring(0, max);
    }

    /** Coded non-PII exception thrown when one loan must be rolled back and listed in {@code migration_diff}. */
    static final class MigrationSkipException extends RuntimeException {
        private final String entityKind;
        private final String figure;
        private final String legacyValue;
        private final String diffCode;

        MigrationSkipException(String entityKind, String figure, String legacyValue, String diffCode) {
            super(diffCode);
            this.entityKind = entityKind;
            this.figure = figure;
            this.legacyValue = legacyValue;
            this.diffCode = diffCode;
        }

        String entityKind() {
            return entityKind;
        }

        String figure() {
            return figure;
        }

        String legacyValue() {
            return legacyValue;
        }

        String diffCode() {
            return diffCode;
        }
    }
}
