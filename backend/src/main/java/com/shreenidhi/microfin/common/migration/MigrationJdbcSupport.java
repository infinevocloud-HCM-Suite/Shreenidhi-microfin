package com.shreenidhi.microfin.common.migration;

import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.asString;
import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.resolveStaffId;
import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.toJson;
import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.toLong;
import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.trimMax;

import com.shreenidhi.microfin.common.security.SystemUser;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Shared JDBC helpers for offline business and group loan migration (T-45 Part B, T-14 Part 2).
 * All logged/stored errors use coded tokens only so no legacy PII leaks.
 */
@Component
@Profile("migration")
@RequiredArgsConstructor
public class MigrationJdbcSupport {

    private final JdbcTemplate jdbc;

    public Long startRun(String stepName, String mode) {
        jdbc.update(
            "INSERT INTO sn_legacy.migration_run (step_name, mode, started_at, status) VALUES (?, ?, NOW(3), 'RUNNING')",
            stepName, mode
        );
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    public void finishRun(Long runId, String status, Map<String, Object> counts, String errorCode) {
        String countsJson = counts == null ? null : toJson(counts);
        jdbc.update(
            "UPDATE sn_legacy.migration_run SET finished_at = NOW(3), status = ?, counts_json = ?, error_summary = ? WHERE id = ?",
            status, countsJson, trimMax(errorCode, 1000), runId
        );
    }

    public void recordDiff(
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

    /** A listed-but-settled line (status RESOLVED): kept for the owner's report, never a gate for the run. */
    public void recordResolvedDiff(
        Long runId,
        String loanType,
        String kind,
        String legacyKey,
        String figure,
        String legacyVal,
        String newVal,
        String reason
    ) {
        jdbc.update(
            "INSERT INTO sn_legacy.migration_diff "
                + "(run_id, loan_type, entity_kind, legacy_key, figure, legacy_value, new_value, difference, status, chosen_source, reason) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'RESOLVED', 'NEW', ?)",
            runId, loanType, kind, trimMax(legacyKey, 64), trimMax(figure, 64),
            trimMax(legacyVal, 255), trimMax(newVal, 255), trimMax(reason, 255), trimMax(reason, 500)
        );
    }

    public void upsertIdMap(String kind, long legacyId, String code, String schema, String table, Long targetId) {
        jdbc.update(
            "INSERT INTO sn_legacy.migration_id_map "
                + "(entity_kind, legacy_id, legacy_code, target_schema, target_table, target_id, updated_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, NOW(3)) "
                + "ON DUPLICATE KEY UPDATE legacy_code = VALUES(legacy_code), target_id = VALUES(target_id), updated_at = NOW(3)",
            kind, legacyId, trimMax(code, 64), schema, table, targetId
        );
    }

    public Map<Long, Long> loadIdMap(String kind) {
        Map<Long, Long> map = new HashMap<>();
        for (Map<String, Object> row : jdbc.queryForList(
            "SELECT legacy_id, target_id FROM sn_legacy.migration_id_map WHERE entity_kind = ?", kind)) {
            map.put(toLong(row.get("legacy_id")), toLong(row.get("target_id")));
        }
        return map;
    }

    public Map<String, Long> loadIdMapByCode(String kind) {
        Map<String, Long> map = new HashMap<>();
        for (Map<String, Object> row : jdbc.queryForList(
            "SELECT legacy_id, legacy_code, target_id FROM sn_legacy.migration_id_map WHERE entity_kind = ?", kind)) {
            Long targetId = toLong(row.get("target_id"));
            String code = trimMax(asString(row.get("legacy_code")), 64);
            if (code != null) {
                map.putIfAbsent(code, targetId);
            }
            if (row.get("legacy_id") != null) {
                map.putIfAbsent(String.valueOf(row.get("legacy_id")), targetId);
            }
        }
        return map;
    }

    public Map<String, Long> loadUserCodeMap() {
        Map<String, Long> map = new HashMap<>();
        for (Map<String, Object> row : jdbc.queryForList(
            "SELECT id, employee_code FROM sn_core.users WHERE employee_code IS NOT NULL")) {
            map.put(String.valueOf(row.get("employee_code")).trim(), toLong(row.get("id")));
        }
        return map;
    }

    public Map<Long, String> loadBranchCodes() {
        Map<Long, String> map = new HashMap<>();
        for (Map<String, Object> row : jdbc.queryForList("SELECT id, code FROM sn_core.branch")) {
            map.put(toLong(row.get("id")), String.valueOf(row.get("code")));
        }
        return map;
    }

    public Long findProductId(String code) {
        return findProductId(code, "PRODUCT_MISSING_" + code);
    }

    public Long findProductId(String code, String missingCode) {
        List<Long> ids = jdbc.queryForList(
            "SELECT id FROM sn_core.loan_product WHERE code = ? LIMIT 1", Long.class, code);
        if (ids.isEmpty()) {
            throw new IllegalStateException(missingCode);
        }
        return ids.get(0);
    }

    /** Business error code kept as before the T-14 refactor (T-45 `BL_PRODUCT_MISSING`). */
    public Long findBlProductId() {
        return findProductId("BL-STD", "BL_PRODUCT_MISSING");
    }

    public boolean tableExists(String schema, String table) {
        Integer cnt = jdbc.queryForObject(
            "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = ? AND table_name = ?",
            Integer.class, schema, table);
        return cnt != null && cnt > 0;
    }

    public boolean columnExists(String schema, String table, String column) {
        Integer cnt = jdbc.queryForObject(
            "SELECT COUNT(*) FROM information_schema.columns "
                + "WHERE table_schema = ? AND table_name = ? AND column_name = ?",
            Integer.class, schema, table, column);
        return cnt != null && cnt > 0;
    }

    public Map<Long, List<Map<String, Object>>> groupByColumn(String sql, String keyColumn) {
        Map<Long, List<Map<String, Object>>> out = new HashMap<>();
        for (Map<String, Object> row : jdbc.queryForList(sql)) {
            Object key = row.get(keyColumn);
            if (key != null) {
                out.computeIfAbsent(toLong(key), k -> new ArrayList<>()).add(row);
            }
        }
        return out;
    }

    public Map<Long, List<Map<String, Object>>> groupByAppId(String sql) {
        return groupByColumn(sql, "loan_application_id");
    }

    public Long resolveStaffOrList(
        Long runId,
        String loanType,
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
            recordDiff(runId, loanType, "STAFF_UNMAPPED", legacyKey, figure, "UNMAPPED", "SYSTEM_USER", "MISSING_STAFF");
        }
        return SystemUser.ID;
    }
}
