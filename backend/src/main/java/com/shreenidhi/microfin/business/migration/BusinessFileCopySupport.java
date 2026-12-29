package com.shreenidhi.microfin.business.migration;

import static com.shreenidhi.microfin.common.migration.MigrationFileSupport.pickCol;
import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.asString;
import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.toLong;
import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.toNullableLong;
import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.trimMax;

import com.shreenidhi.microfin.common.files.FileCategory;
import com.shreenidhi.microfin.common.files.StoredFile;
import com.shreenidhi.microfin.common.migration.MigrationFileSupport;
import com.shreenidhi.microfin.common.migration.MigrationJdbcSupport;
import com.shreenidhi.microfin.common.security.SystemUser;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * JDBC loaders, legacy type mappers, target inserts, and rule-13 newest-active deduplication for
 * business file migration ({@code loan_files}, {@code shop_verification_files}, {@code disbursement_files}).
 */
@Component
@Profile("migration")
@RequiredArgsConstructor
class BusinessFileCopySupport {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    private final JdbcTemplate jdbc;
    private final MigrationJdbcSupport jdbcSupport;
    private final MigrationFileSupport fileSupport;

    List<BusinessFileTask> loadAllTasks(
        Long runId,
        Set<String> existingCustomerMigs,
        Set<String> existingAppFileMigs,
        Map<String, Integer> sourceTableCounts,
        Map<String, Integer> skippedExistingOut
    ) {
        Map<Long, AppCustomerRef> appMap = loadApplicationCustomerMap();
        Map<String, Long> guarantorMap = loadGuarantorMap();
        List<BusinessFileTask> tasks = new ArrayList<>();

        loadLoanFiles(runId, appMap, guarantorMap, existingCustomerMigs, existingAppFileMigs,
            sourceTableCounts, skippedExistingOut, tasks);
        loadShopVerificationFiles(runId, appMap, existingAppFileMigs, sourceTableCounts, skippedExistingOut, tasks);
        loadDisbursementFiles(runId, appMap, existingAppFileMigs, sourceTableCounts, skippedExistingOut, tasks);
        return tasks;
    }

    void insertTargetRow(BusinessFileTask task, StoredFile stored, String cleanName, long originalSize) {
        Timestamp uploadedTs = task.uploadedAt() != null
            ? task.uploadedAt()
            : Timestamp.valueOf(LocalDateTime.ofInstant(fileSupport.nowInstant(), IST));
        if (task.targetTable() == TargetTable.CUSTOMER_FILE) {
            jdbc.update(
                "INSERT INTO sn_business.customer_file "
                    + "(customer_id, file_type, storage_key, file_name, content_type, size_bytes, "
                    + "original_size_bytes, sha256, uploaded_at, active, migrated_from, created_at, created_by) "
                    + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 1, ?, NOW(3), ?)",
                task.customerId(), task.targetFileType(), stored.key(), trimMax(cleanName, 255),
                stored.contentType(), stored.size(), originalSize, stored.sha256(),
                uploadedTs, task.migratedFrom(), SystemUser.ID
            );
        } else {
            jdbc.update(
                "INSERT INTO sn_business.application_file "
                    + "(application_id, guarantor_id, applies_to, file_type, storage_key, file_name, content_type, "
                    + "size_bytes, original_size_bytes, sha256, uploaded_at, active, migrated_from, created_at, created_by) "
                    + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 1, ?, NOW(3), ?)",
                task.applicationId(), task.guarantorId(), task.appliesTo(), task.targetFileType(),
                stored.key(), trimMax(cleanName, 255), stored.contentType(), stored.size(),
                originalSize, stored.sha256(), uploadedTs, task.migratedFrom(), SystemUser.ID
            );
        }
    }

    /**
     * T-29 rule 13: per (customer_id, file_type), among the <em>migrated</em> rows the newest keeps active = 1 and
     * the older ones become soft-removed. Files uploaded through the application ({@code migrated_from IS NULL})
     * are never touched, and no row is ever re-activated: a removal made by a user (T-33) stays (owner review
     * 2026-12-29).
     */
    void enforceCustomerNewestActive() {
        List<Map<String, Object>> dupGroups = jdbc.queryForList(
            "SELECT customer_id, file_type FROM sn_business.customer_file "
                + "WHERE migrated_from IS NOT NULL "
                + "GROUP BY customer_id, file_type HAVING COUNT(*) > 1");
        for (Map<String, Object> grp : dupGroups) {
            Long customerId = toLong(grp.get("customer_id"));
            String fileType = asString(grp.get("file_type"));
            List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id FROM sn_business.customer_file "
                    + "WHERE customer_id = ? AND file_type = ? AND migrated_from IS NOT NULL "
                    + "ORDER BY uploaded_at DESC, id DESC",
                customerId, fileType);
            for (int i = 1; i < rows.size(); i++) {
                Long rowId = toLong(rows.get(i).get("id"));
                jdbc.update(
                    "UPDATE sn_business.customer_file SET active = 0, "
                        + "removed_at = COALESCE(removed_at, uploaded_at, NOW(3)), "
                        + "removed_by = ?, remove_reason = 'older legacy file' "
                        + "WHERE id = ? AND active = 1 AND migrated_from IS NOT NULL",
                    SystemUser.ID, rowId);
            }
        }
    }

    Map<String, Integer> queryTargetCounts() {
        Map<String, Integer> out = new LinkedHashMap<>();
        out.put("customer_file", countQuery("SELECT COUNT(*) FROM sn_business.customer_file WHERE migrated_from IS NOT NULL"));
        out.put("application_file", countQuery("SELECT COUNT(*) FROM sn_business.application_file WHERE migrated_from IS NOT NULL"));
        return out;
    }

    private int countQuery(String sql) {
        Integer c = jdbc.queryForObject(sql, Integer.class);
        return c == null ? 0 : c;
    }

    private void loadLoanFiles(
        Long runId,
        Map<Long, AppCustomerRef> appMap,
        Map<String, Long> guarantorMap,
        Set<String> existingCustomerMigs,
        Set<String> existingAppFileMigs,
        Map<String, Integer> sourceTableCounts,
        Map<String, Integer> skippedExistingOut,
        List<BusinessFileTask> tasks
    ) {
        if (!jdbcSupport.tableExists("sn_legacy", "loan_files")) {
            sourceTableCounts.put("loan_files", 0);
            return;
        }
        Set<String> cols = fileSupport.columnSet("sn_legacy", "loan_files");
        String appCol = pickCol(cols, "loan_application_id", "application_id");
        String typeCol = pickCol(cols, "file_type", "document_type", "type");
        String urlCol = pickCol(cols, "file_url", "url", "s3_url", "file_path", "path");
        String nameCol = pickCol(cols, "file_name", "original_file_name", "filename", "name");
        String tsCol = pickCol(cols, "uploaded_at", "created_at", "upload_date", "created_date");

        String sql = "SELECT id"
            + (appCol != null ? ", " + appCol + " AS app_id" : ", NULL AS app_id")
            + (typeCol != null ? ", " + typeCol + " AS ftype" : ", NULL AS ftype")
            + (urlCol != null ? ", " + urlCol + " AS furl" : ", NULL AS furl")
            + (nameCol != null ? ", " + nameCol + " AS fname" : ", NULL AS fname")
            + (tsCol != null ? ", " + tsCol + " AS uts" : ", NULL AS uts")
            + " FROM sn_legacy.loan_files ORDER BY id";

        List<Map<String, Object>> rows = jdbc.queryForList(sql);
        sourceTableCounts.put("loan_files", rows.size());

        for (Map<String, Object> r : rows) {
            long id = toLong(r.get("id"));
            String codedKey = "LF-" + id;
            Long legacyAppId = toNullableLong(r.get("app_id"));
            AppCustomerRef appRef = legacyAppId == null ? null : appMap.get(legacyAppId);
            String rawType = asString(r.get("ftype"));
            MappedLoanFileType mapped = mapLoanFileType(rawType);
            if (mapped == null) {
                fileSupport.recordDiff(runId, "BUSINESS", "FILE_UNKNOWN_TYPE", codedKey,
                    "file_type", "UNKNOWN", "SKIPPED", "UNKNOWN_FILE_TYPE");
                skippedExistingOut.merge("preFailed", 1, Integer::sum);
                continue;
            }
            if (appRef == null) {
                fileSupport.recordDiff(runId, "BUSINESS", "FILE_PREREQ_MISSING", codedKey,
                    "application_id", "MISSING", "SKIPPED", "MISSING_APPLICATION");
                skippedExistingOut.merge("preFailed", 1, Integer::sum);
                continue;
            }
            if (mapped.guarantorSeq() == null) {
                String mig = String.valueOf(id);
                if (existingCustomerMigs.contains(mig)) {
                    skippedExistingOut.merge("skipped", 1, Integer::sum);
                    continue;
                }
                tasks.add(new BusinessFileTask(
                    codedKey, TargetTable.CUSTOMER_FILE, FileCategory.CUSTOMER_DOCUMENT,
                    appRef.customerId(), null, null, null, mapped.fileType(),
                    mig, asString(r.get("furl")), asString(r.get("fname")), toTimestamp(r.get("uts"))
                ));
            } else {
                String mig = "LF-" + id;
                if (existingAppFileMigs.contains(mig)) {
                    skippedExistingOut.merge("skipped", 1, Integer::sum);
                    continue;
                }
                Long guarantorId = guarantorMap.get(appRef.appId() + ":" + mapped.guarantorSeq());
                if (guarantorId == null) {
                    fileSupport.recordDiff(runId, "BUSINESS", "FILE_PREREQ_MISSING", codedKey,
                        "guarantor_id", "MISSING", "SKIPPED", "MISSING_GUARANTOR");
                    skippedExistingOut.merge("preFailed", 1, Integer::sum);
                    continue;
                }
                tasks.add(new BusinessFileTask(
                    codedKey, TargetTable.APPLICATION_FILE, FileCategory.LOAN_DOCUMENT,
                    appRef.customerId(), appRef.appId(), guarantorId, "GUARANTOR", mapped.fileType(),
                    mig, asString(r.get("furl")), asString(r.get("fname")), toTimestamp(r.get("uts"))
                ));
            }
        }
    }

    private void loadShopVerificationFiles(
        Long runId,
        Map<Long, AppCustomerRef> appMap,
        Set<String> existingAppFileMigs,
        Map<String, Integer> sourceTableCounts,
        Map<String, Integer> skippedExistingOut,
        List<BusinessFileTask> tasks
    ) {
        if (!jdbcSupport.tableExists("sn_legacy", "shop_verification_files")) {
            sourceTableCounts.put("shop_verification_files", 0);
            return;
        }
        Set<String> cols = fileSupport.columnSet("sn_legacy", "shop_verification_files");
        String appCol = pickCol(cols, "loan_application_id", "application_id");
        String svCol = pickCol(cols, "shop_verification_id", "shop_verification_record_id", "verification_id");
        String typeCol = pickCol(cols, "file_type", "document_type", "type");
        String urlCol = pickCol(cols, "file_url", "url", "s3_url", "file_path", "path");
        String nameCol = pickCol(cols, "file_name", "original_file_name", "filename", "name");
        String tsCol = pickCol(cols, "uploaded_at", "created_at", "upload_date", "created_date");

        String joinSql = (appCol == null && svCol != null && jdbcSupport.tableExists("sn_legacy", "shop_verification_records"))
            ? " LEFT JOIN sn_legacy.shop_verification_records svr ON svr.id = f." + svCol
            : "";
        String appExpr = appCol != null ? "f." + appCol : (joinSql.isEmpty() ? "NULL" : "svr.loan_application_id");

        String sql = "SELECT f.id, " + appExpr + " AS app_id"
            + (typeCol != null ? ", f." + typeCol + " AS ftype" : ", NULL AS ftype")
            + (urlCol != null ? ", f." + urlCol + " AS furl" : ", NULL AS furl")
            + (nameCol != null ? ", f." + nameCol + " AS fname" : ", NULL AS fname")
            + (tsCol != null ? ", f." + tsCol + " AS uts" : ", NULL AS uts")
            + " FROM sn_legacy.shop_verification_files f" + joinSql + " ORDER BY f.id";

        List<Map<String, Object>> rows = jdbc.queryForList(sql);
        sourceTableCounts.put("shop_verification_files", rows.size());

        for (Map<String, Object> r : rows) {
            long id = toLong(r.get("id"));
            String codedKey = "SVF-" + id;
            String mig = "SVF-" + id;
            if (existingAppFileMigs.contains(mig)) {
                skippedExistingOut.merge("skipped", 1, Integer::sum);
                continue;
            }
            Long legacyAppId = toNullableLong(r.get("app_id"));
            AppCustomerRef appRef = legacyAppId == null ? null : appMap.get(legacyAppId);
            String shopType = mapShopFileType(asString(r.get("ftype")));
            if (shopType == null) {
                fileSupport.recordDiff(runId, "BUSINESS", "FILE_UNKNOWN_TYPE", codedKey,
                    "file_type", "UNKNOWN", "SKIPPED", "UNKNOWN_FILE_TYPE");
                skippedExistingOut.merge("preFailed", 1, Integer::sum);
                continue;
            }
            if (appRef == null) {
                fileSupport.recordDiff(runId, "BUSINESS", "FILE_PREREQ_MISSING", codedKey,
                    "application_id", "MISSING", "SKIPPED", "MISSING_APPLICATION");
                skippedExistingOut.merge("preFailed", 1, Integer::sum);
                continue;
            }
            tasks.add(new BusinessFileTask(
                codedKey, TargetTable.APPLICATION_FILE, FileCategory.LOAN_DOCUMENT,
                appRef.customerId(), appRef.appId(), null, "SHOP", shopType,
                mig, asString(r.get("furl")), asString(r.get("fname")), toTimestamp(r.get("uts"))
            ));
        }
    }

    private void loadDisbursementFiles(
        Long runId,
        Map<Long, AppCustomerRef> appMap,
        Set<String> existingAppFileMigs,
        Map<String, Integer> sourceTableCounts,
        Map<String, Integer> skippedExistingOut,
        List<BusinessFileTask> tasks
    ) {
        if (!jdbcSupport.tableExists("sn_legacy", "disbursement_files")) {
            sourceTableCounts.put("disbursement_files", 0);
            return;
        }
        Set<String> cols = fileSupport.columnSet("sn_legacy", "disbursement_files");
        String appCol = pickCol(cols, "loan_application_id", "application_id");
        String disbCol = pickCol(cols, "disbursement_id", "disbursement_record_id");
        String urlCol = pickCol(cols, "file_url", "url", "s3_url", "file_path", "path");
        String nameCol = pickCol(cols, "file_name", "original_file_name", "filename", "name");
        String tsCol = pickCol(cols, "uploaded_at", "created_at", "upload_date", "created_date");

        String joinSql = (appCol == null && disbCol != null && jdbcSupport.tableExists("sn_legacy", "disbursement_records"))
            ? " LEFT JOIN sn_legacy.disbursement_records dr ON dr.id = f." + disbCol
            : "";
        String appExpr = appCol != null ? "f." + appCol : (joinSql.isEmpty() ? "NULL" : "dr.loan_application_id");

        String sql = "SELECT f.id, " + appExpr + " AS app_id"
            + (urlCol != null ? ", f." + urlCol + " AS furl" : ", NULL AS furl")
            + (nameCol != null ? ", f." + nameCol + " AS fname" : ", NULL AS fname")
            + (tsCol != null ? ", f." + tsCol + " AS uts" : ", NULL AS uts")
            + " FROM sn_legacy.disbursement_files f" + joinSql + " ORDER BY f.id";

        List<Map<String, Object>> rows = jdbc.queryForList(sql);
        sourceTableCounts.put("disbursement_files", rows.size());

        for (Map<String, Object> r : rows) {
            long id = toLong(r.get("id"));
            String codedKey = "DF-" + id;
            String mig = "DF-" + id;
            if (existingAppFileMigs.contains(mig)) {
                skippedExistingOut.merge("skipped", 1, Integer::sum);
                continue;
            }
            Long legacyAppId = toNullableLong(r.get("app_id"));
            AppCustomerRef appRef = legacyAppId == null ? null : appMap.get(legacyAppId);
            if (appRef == null) {
                fileSupport.recordDiff(runId, "BUSINESS", "FILE_PREREQ_MISSING", codedKey,
                    "application_id", "MISSING", "SKIPPED", "MISSING_APPLICATION");
                skippedExistingOut.merge("preFailed", 1, Integer::sum);
                continue;
            }
            tasks.add(new BusinessFileTask(
                codedKey, TargetTable.APPLICATION_FILE, FileCategory.LOAN_DOCUMENT,
                appRef.customerId(), appRef.appId(), null, "DISBURSEMENT", "OTHER",
                mig, asString(r.get("furl")), asString(r.get("fname")), toTimestamp(r.get("uts"))
            ));
        }
    }

    private Map<Long, AppCustomerRef> loadApplicationCustomerMap() {
        Map<Long, AppCustomerRef> out = new HashMap<>();
        for (Map<String, Object> row : jdbc.queryForList(
            "SELECT id, customer_id, migrated_from FROM sn_business.loan_application WHERE migrated_from IS NOT NULL")) {
            Long legId = toNullableLong(row.get("migrated_from"));
            if (legId != null) {
                out.put(legId, new AppCustomerRef(toLong(row.get("id")), toLong(row.get("customer_id"))));
            }
        }
        return out;
    }

    private Map<String, Long> loadGuarantorMap() {
        Map<String, Long> out = new HashMap<>();
        for (Map<String, Object> row : jdbc.queryForList(
            "SELECT id, application_id, seq_no, active FROM sn_business.guarantor ORDER BY active DESC, id")) {
            String key = toLong(row.get("application_id")) + ":" + row.get("seq_no");
            out.putIfAbsent(key, toLong(row.get("id")));
        }
        return out;
    }

    static MappedLoanFileType mapLoanFileType(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String u = raw.trim().toUpperCase(Locale.ROOT);
        return switch (u) {
            case "BORROWER_PHOTO", "PHOTO", "APPLICANT_PHOTO" -> new MappedLoanFileType(null, "PHOTO");
            case "AADHAR", "AADHAAR", "APPLICANT_AADHAR", "APPLICANT_AADHAAR" -> new MappedLoanFileType(null, "AADHAAR");
            case "PAN", "PAN_CARD", "APPLICANT_PAN" -> new MappedLoanFileType(null, "PAN");
            case "ADDRESS_PROOF_FILE", "ADDRESS_PROOF" -> new MappedLoanFileType(null, "ADDRESS_PROOF");
            case "SIGNATURE", "APPLICANT_SIGNATURE" -> new MappedLoanFileType(null, "SIGNATURE");
            case "BANK_STATEMENT" -> new MappedLoanFileType(null, "BANK_STATEMENT");
            case "SIGNED_CHEQUES", "CHEQUE", "SIGNED_CHEQUE" -> new MappedLoanFileType(null, "CHEQUE");
            case "BUSINESS_PROOF_FILE", "BUSINESS_PROOF", "OTHER" -> new MappedLoanFileType(null, "OTHER");
            case "GUARANTOR1_AADHAR", "GUARANTOR1_AADHAAR" -> new MappedLoanFileType(1, "AADHAAR");
            case "GUARANTOR1_SIGNATURE" -> new MappedLoanFileType(1, "SIGNATURE");
            case "GUARANTOR1_PHOTO" -> new MappedLoanFileType(1, "PHOTO");
            case "GUARANTOR1_PAN" -> new MappedLoanFileType(1, "PAN");
            case "GUARANTOR2_AADHAR", "GUARANTOR2_AADHAAR" -> new MappedLoanFileType(2, "AADHAAR");
            case "GUARANTOR2_SIGNATURE" -> new MappedLoanFileType(2, "SIGNATURE");
            case "GUARANTOR2_PHOTO" -> new MappedLoanFileType(2, "PHOTO");
            case "GUARANTOR2_PAN" -> new MappedLoanFileType(2, "PAN");
            default -> null;
        };
    }

    /** Rule 12 shop photo map; {@code null} (unknown or blank type) means skip and list (rule 15). */
    static String mapShopFileType(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String u = raw.trim().toUpperCase(Locale.ROOT);
        if (u.contains("INTERIOR") || u.contains("INSIDE")) {
            return "SHOP_INSIDE";
        }
        if (u.contains("FRONT")) {
            return "SHOP_FRONT";
        }
        return null;
    }

    private static Timestamp toTimestamp(Object val) {
        if (val == null) {
            return null;
        }
        if (val instanceof Timestamp ts) {
            return ts;
        }
        if (val instanceof LocalDateTime ldt) {
            return Timestamp.valueOf(ldt);
        }
        if (val instanceof Instant inst) {
            return Timestamp.from(inst);
        }
        if (val instanceof java.sql.Date d) {
            return Timestamp.valueOf(d.toLocalDate().atStartOfDay());
        }
        return null;
    }

    enum TargetTable {
        CUSTOMER_FILE,
        APPLICATION_FILE
    }

    record AppCustomerRef(Long appId, Long customerId) {
    }

    record MappedLoanFileType(Integer guarantorSeq, String fileType) {
    }

    record BusinessFileTask(
        String codedKey,
        TargetTable targetTable,
        FileCategory category,
        Long customerId,
        Long applicationId,
        Long guarantorId,
        String appliesTo,
        String targetFileType,
        String migratedFrom,
        String rawUrl,
        String rawFileName,
        Timestamp uploadedAt
    ) {
    }
}
