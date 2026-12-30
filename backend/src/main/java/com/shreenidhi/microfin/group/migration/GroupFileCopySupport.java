package com.shreenidhi.microfin.group.migration;

import static com.shreenidhi.microfin.common.migration.MigrationFileSupport.pickCol;
import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.asString;
import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.resolveStaffId;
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
 * JDBC loaders, legacy file-type mappers, target {@code member_file} inserts, and T-29 rule-14
 * {@code loan_documents -> sn_group.loan_document} matching for group migration.
 */
@Component
@Profile("migration")
@RequiredArgsConstructor
class GroupFileCopySupport {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    private final JdbcTemplate jdbc;
    private final MigrationJdbcSupport jdbcSupport;
    private final MigrationFileSupport fileSupport;

    List<GroupFileTask> loadAllTasks(
        Long runId,
        Set<String> existingMemberFileMigs,
        Map<String, Integer> sourceTableCounts,
        Map<String, Integer> skippedExistingOut
    ) {
        Map<String, Long> memberMap = jdbcSupport.loadIdMapByCode("MEMBER");
        Map<Long, NomineeRef> nomineeByLegacyId = loadNomineeMap();
        List<GroupFileTask> tasks = new ArrayList<>();

        loadMemberFiles(runId, memberMap, existingMemberFileMigs, sourceTableCounts, skippedExistingOut, tasks);
        loadNomineeFiles(runId, nomineeByLegacyId, existingMemberFileMigs, sourceTableCounts, skippedExistingOut, tasks);
        return tasks;
    }

    void insertMemberFile(GroupFileTask task, StoredFile stored, String cleanName, long originalSize) {
        Timestamp uploadedTs = task.uploadedAt() != null
            ? task.uploadedAt()
            : Timestamp.valueOf(LocalDateTime.ofInstant(fileSupport.nowInstant(), IST));
        jdbc.update(
            "INSERT INTO sn_group.member_file "
                + "(member_id, nominee_id, applies_to, file_type, storage_key, file_name, content_type, "
                + "size_bytes, original_size_bytes, sha256, uploaded_at, active, migrated_from, created_at, created_by) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 1, ?, NOW(3), ?)",
            task.memberId(), task.nomineeId(), task.appliesTo(), task.targetFileType(),
            stored.key(), trimMax(cleanName, 255), stored.contentType(), stored.size(),
            originalSize, stored.sha256(), uploadedTs, task.migratedFrom(), SystemUser.ID
        );
    }

    /** Matches {@code sn_legacy.loan_documents} to copied {@code sn_group.member_file} rows (T-29 rule 14). */
    LoanDocResult linkLoanDocuments(Long runId, Map<String, Integer> sourceTableCounts) {
        if (!jdbcSupport.tableExists("sn_legacy", "loan_documents")) {
            sourceTableCounts.put("loan_documents", 0);
            return new LoanDocResult(0, 0, 0);
        }
        Set<String> cols = fileSupport.columnSet("sn_legacy", "loan_documents");
        String loanCol = pickCol(cols, "member_loan_id", "loan_application_id");
        String ownerCol = pickCol(cols, "applies_to", "person_type", "document_owner", "owner_type");
        String typeCol = pickCol(cols, "file_type", "document_type", "doc_type", "type");
        String mfCol = pickCol(cols, "member_file_id");
        String nfCol = pickCol(cols, "nominee_file_id");
        String statusCol = pickCol(cols, "verification_status", "status");
        String byCol = pickCol(cols, "verified_by", "updated_by", "checked_by");
        String atCol = pickCol(cols, "verified_at", "updated_at", "checked_at", "created_at");
        String remarksCol = pickCol(cols, "remarks", "rejection_reason", "comment");

        String sql = "SELECT id"
            + (loanCol != null ? ", " + loanCol + " AS loan_ref" : ", NULL AS loan_ref")
            + (ownerCol != null ? ", " + ownerCol + " AS owner_raw" : ", NULL AS owner_raw")
            + (typeCol != null ? ", " + typeCol + " AS ftype" : ", NULL AS ftype")
            + (mfCol != null ? ", " + mfCol + " AS mf_ref" : ", NULL AS mf_ref")
            + (nfCol != null ? ", " + nfCol + " AS nf_ref" : ", NULL AS nf_ref")
            + (statusCol != null ? ", " + statusCol + " AS vstatus" : ", NULL AS vstatus")
            + (byCol != null ? ", " + byCol + " AS vby" : ", NULL AS vby")
            + (atCol != null ? ", " + atCol + " AS vat" : ", NULL AS vat")
            + (remarksCol != null ? ", " + remarksCol + " AS rmks" : ", NULL AS rmks")
            + " FROM sn_legacy.loan_documents ORDER BY id";

        List<Map<String, Object>> rows = jdbc.queryForList(sql);
        sourceTableCounts.put("loan_documents", rows.size());

        Set<String> existingDocMigs = new HashSet<>(jdbc.queryForList(
            "SELECT migrated_from FROM sn_group.loan_document WHERE migrated_from IS NOT NULL", String.class));
        Map<String, GroupAppRef> appByRef = loadGroupAppMap();
        Map<String, Long> memberFileByMig = loadMemberFileByMig();
        Map<String, Long> memberFileByKey = loadMemberFileByCompositeKey();
        Map<Long, Long> userByLeg = jdbcSupport.loadIdMap("USER");
        Map<String, Long> userByCode = jdbcSupport.loadUserCodeMap();

        int linked = 0;
        int existing = 0;
        int unmatched = 0;
        Set<String> usedAppFilePairs = new HashSet<>(jdbc.queryForList(
            "SELECT CONCAT(application_id, ':', member_file_id) FROM sn_group.loan_document", String.class));

        for (Map<String, Object> r : rows) {
            long id = toLong(r.get("id"));
            String mig = String.valueOf(id);
            if (existingDocMigs.contains(mig)) {
                existing++;
                continue;
            }
            String codedKey = "LD-" + id;
            String loanRef = asString(r.get("loan_ref"));
            GroupAppRef appRef = loanRef == null ? null : appByRef.get(loanRef.trim());
            if (appRef == null) {
                unmatched++;
                fileSupport.recordDiff(runId, "GROUP", "LOAN_DOC_UNMATCHED", codedKey,
                    "application_id", "MISSING", "SKIPPED", "MISSING_GROUP_APPLICATION");
                continue;
            }

            Long targetMemberFileId = resolveMatchedMemberFile(
                r, appRef.memberId(), memberFileByMig, memberFileByKey);
            if (targetMemberFileId == null) {
                unmatched++;
                fileSupport.recordDiff(runId, "GROUP", "LOAN_DOC_UNMATCHED", codedKey,
                    "member_file", "UNMATCHED", "SKIPPED", "UNMATCHED_LOAN_DOCUMENT");
                continue;
            }
            String pairKey = appRef.appId() + ":" + targetMemberFileId;
            if (!usedAppFilePairs.add(pairKey)) {
                unmatched++;
                fileSupport.recordDiff(runId, "GROUP", "LOAN_DOC_DUPLICATE", codedKey,
                    "application_file", "DUPLICATE", "SKIPPED", "DUPLICATE_LOAN_DOCUMENT");
                continue;
            }

            String status = mapDocStatus(asString(r.get("vstatus")));
            Long verifiedBy = "PENDING".equals(status) ? null : resolveStaffIdOrSystem(
                asString(r.get("vby")), userByLeg, userByCode);
            Timestamp verifiedAt = "PENDING".equals(status) ? null : coalesceTs(
                toTimestamp(r.get("vat")), Timestamp.valueOf(LocalDateTime.ofInstant(fileSupport.nowInstant(), IST)));
            String remarks = trimMax(asString(r.get("rmks")), 300);
            if ("REJECTED".equals(status) && (remarks == null || remarks.isBlank())) {
                remarks = "Legacy rejected";
            }

            jdbc.update(
                "INSERT INTO sn_group.loan_document "
                    + "(application_id, member_file_id, verification_status, verified_by, verified_at, "
                    + "remarks, migrated_from, created_at, created_by) "
                    + "VALUES (?, ?, ?, ?, ?, ?, ?, NOW(3), ?)",
                appRef.appId(), targetMemberFileId, status, verifiedBy, verifiedAt,
                remarks, mig, SystemUser.ID
            );
            linked++;
        }
        return new LoanDocResult(linked, existing, unmatched);
    }

    Map<String, Integer> queryTargetCounts() {
        Map<String, Integer> out = new LinkedHashMap<>();
        out.put("member_file", countQuery("SELECT COUNT(*) FROM sn_group.member_file WHERE migrated_from IS NOT NULL"));
        out.put("loan_document", countQuery("SELECT COUNT(*) FROM sn_group.loan_document WHERE migrated_from IS NOT NULL"));
        return out;
    }

    private int countQuery(String sql) {
        Integer c = jdbc.queryForObject(sql, Integer.class);
        return c == null ? 0 : c;
    }

    private void loadMemberFiles(
        Long runId,
        Map<String, Long> memberMap,
        Set<String> existingMemberFileMigs,
        Map<String, Integer> sourceTableCounts,
        Map<String, Integer> skippedExistingOut,
        List<GroupFileTask> tasks
    ) {
        if (!jdbcSupport.tableExists("sn_legacy", "member_files")) {
            sourceTableCounts.put("member_files", 0);
            return;
        }
        Set<String> cols = fileSupport.columnSet("sn_legacy", "member_files");
        String memCol = pickCol(cols, "member_id");
        String typeCol = pickCol(cols, "file_type", "document_type", "type");
        String urlCol = pickCol(cols, "file_url", "url", "s3_url", "file_path", "path");
        String nameCol = pickCol(cols, "file_name", "original_file_name", "filename", "name");
        String tsCol = pickCol(cols, "uploaded_at", "created_at", "upload_date", "created_date");

        String sql = "SELECT id"
            + (memCol != null ? ", " + memCol + " AS mem_ref" : ", NULL AS mem_ref")
            + (typeCol != null ? ", " + typeCol + " AS ftype" : ", NULL AS ftype")
            + (urlCol != null ? ", " + urlCol + " AS furl" : ", NULL AS furl")
            + (nameCol != null ? ", " + nameCol + " AS fname" : ", NULL AS fname")
            + (tsCol != null ? ", " + tsCol + " AS uts" : ", NULL AS uts")
            + " FROM sn_legacy.member_files ORDER BY id";

        List<Map<String, Object>> rows = jdbc.queryForList(sql);
        sourceTableCounts.put("member_files", rows.size());

        for (Map<String, Object> r : rows) {
            long id = toLong(r.get("id"));
            String mig = "M-" + id;
            String codedKey = mig;
            if (existingMemberFileMigs.contains(mig)) {
                skippedExistingOut.merge("skipped", 1, Integer::sum);
                continue;
            }
            String memRef = asString(r.get("mem_ref"));
            Long targetMemberId = memRef == null ? null : memberMap.get(memRef.trim());
            if (targetMemberId == null) {
                fileSupport.recordDiff(runId, "GROUP", "FILE_PREREQ_MISSING", codedKey,
                    "member_id", "MISSING", "SKIPPED", "MISSING_MEMBER");
                skippedExistingOut.merge("preFailed", 1, Integer::sum);
                continue;
            }
            String mappedType = mapGroupFileType(asString(r.get("ftype")));
            if (mappedType == null) {
                fileSupport.recordDiff(runId, "GROUP", "FILE_UNKNOWN_TYPE", codedKey,
                    "file_type", "UNKNOWN", "SKIPPED", "UNKNOWN_FILE_TYPE");
                skippedExistingOut.merge("preFailed", 1, Integer::sum);
                continue;
            }
            tasks.add(new GroupFileTask(
                codedKey, FileCategory.MEMBER_DOCUMENT, targetMemberId, null, "MEMBER",
                mappedType, mig, asString(r.get("furl")), asString(r.get("fname")), toTimestamp(r.get("uts"))
            ));
        }
    }

    private void loadNomineeFiles(
        Long runId,
        Map<Long, NomineeRef> nomineeByLegacyId,
        Set<String> existingMemberFileMigs,
        Map<String, Integer> sourceTableCounts,
        Map<String, Integer> skippedExistingOut,
        List<GroupFileTask> tasks
    ) {
        if (!jdbcSupport.tableExists("sn_legacy", "nominee_files")) {
            sourceTableCounts.put("nominee_files", 0);
            return;
        }
        Set<String> cols = fileSupport.columnSet("sn_legacy", "nominee_files");
        String nomCol = pickCol(cols, "nominee_id");
        String typeCol = pickCol(cols, "file_type", "document_type", "type");
        String urlCol = pickCol(cols, "file_url", "url", "s3_url", "file_path", "path");
        String nameCol = pickCol(cols, "file_name", "original_file_name", "filename", "name");
        String tsCol = pickCol(cols, "uploaded_at", "created_at", "upload_date", "created_date");

        String sql = "SELECT id"
            + (nomCol != null ? ", " + nomCol + " AS nom_ref" : ", NULL AS nom_ref")
            + (typeCol != null ? ", " + typeCol + " AS ftype" : ", NULL AS ftype")
            + (urlCol != null ? ", " + urlCol + " AS furl" : ", NULL AS furl")
            + (nameCol != null ? ", " + nameCol + " AS fname" : ", NULL AS fname")
            + (tsCol != null ? ", " + tsCol + " AS uts" : ", NULL AS uts")
            + " FROM sn_legacy.nominee_files ORDER BY id";

        List<Map<String, Object>> rows = jdbc.queryForList(sql);
        sourceTableCounts.put("nominee_files", rows.size());

        for (Map<String, Object> r : rows) {
            long id = toLong(r.get("id"));
            String mig = "N-" + id;
            String codedKey = mig;
            if (existingMemberFileMigs.contains(mig)) {
                skippedExistingOut.merge("skipped", 1, Integer::sum);
                continue;
            }
            Long legacyNomId = toNullableLong(r.get("nom_ref"));
            NomineeRef nomRef = legacyNomId == null ? null : nomineeByLegacyId.get(legacyNomId);
            if (nomRef == null) {
                fileSupport.recordDiff(runId, "GROUP", "FILE_PREREQ_MISSING", codedKey,
                    "nominee_id", "MISSING", "SKIPPED", "MISSING_NOMINEE");
                skippedExistingOut.merge("preFailed", 1, Integer::sum);
                continue;
            }
            String mappedType = mapGroupFileType(asString(r.get("ftype")));
            if (mappedType == null) {
                fileSupport.recordDiff(runId, "GROUP", "FILE_UNKNOWN_TYPE", codedKey,
                    "file_type", "UNKNOWN", "SKIPPED", "UNKNOWN_FILE_TYPE");
                skippedExistingOut.merge("preFailed", 1, Integer::sum);
                continue;
            }
            tasks.add(new GroupFileTask(
                codedKey, FileCategory.MEMBER_DOCUMENT, nomRef.memberId(), nomRef.nomineeId(), "NOMINEE",
                mappedType, mig, asString(r.get("furl")), asString(r.get("fname")), toTimestamp(r.get("uts"))
            ));
        }
    }

    private Long resolveMatchedMemberFile(
        Map<String, Object> docRow,
        Long memberId,
        Map<String, Long> memberFileByMig,
        Map<String, Long> memberFileByKey
    ) {
        Long mfId = toNullableLong(docRow.get("mf_ref"));
        if (mfId != null && memberFileByMig.containsKey("M-" + mfId)) {
            return memberFileByMig.get("M-" + mfId);
        }
        Long nfId = toNullableLong(docRow.get("nf_ref"));
        if (nfId != null && memberFileByMig.containsKey("N-" + nfId)) {
            return memberFileByMig.get("N-" + nfId);
        }
        String rawType = asString(docRow.get("ftype"));
        String owner = resolveOwner(asString(docRow.get("owner_raw")), rawType);
        String fileType = mapGroupFileType(rawType);
        if (fileType == null) {
            return null;
        }
        return memberFileByKey.get(memberId + ":" + owner + ":" + fileType);
    }

    private Map<Long, NomineeRef> loadNomineeMap() {
        Map<Long, NomineeRef> out = new HashMap<>();
        for (Map<String, Object> row : jdbc.queryForList(
            "SELECT id, member_id, migrated_from FROM sn_group.nominee WHERE migrated_from IS NOT NULL")) {
            Long legId = toNullableLong(row.get("migrated_from"));
            if (legId != null) {
                out.put(legId, new NomineeRef(toLong(row.get("id")), toLong(row.get("member_id"))));
            }
        }
        return out;
    }

    private Map<String, GroupAppRef> loadGroupAppMap() {
        Map<String, GroupAppRef> out = new HashMap<>();
        for (Map<String, Object> row : jdbc.queryForList(
            "SELECT id, application_number, member_id, migrated_from FROM sn_group.member_loan_application WHERE migrated_from IS NOT NULL")) {
            GroupAppRef ref = new GroupAppRef(toLong(row.get("id")), toLong(row.get("member_id")));
            String appNum = asString(row.get("application_number"));
            if (appNum != null) {
                out.put(appNum.trim(), ref);
            }
            out.putIfAbsent(String.valueOf(row.get("migrated_from")), ref);
        }
        return out;
    }

    private Map<String, Long> loadMemberFileByMig() {
        Map<String, Long> out = new HashMap<>();
        for (Map<String, Object> row : jdbc.queryForList(
            "SELECT id, migrated_from FROM sn_group.member_file WHERE migrated_from IS NOT NULL")) {
            out.put(asString(row.get("migrated_from")), toLong(row.get("id")));
        }
        return out;
    }

    private Map<String, Long> loadMemberFileByCompositeKey() {
        Map<String, Long> out = new HashMap<>();
        for (Map<String, Object> row : jdbc.queryForList(
            "SELECT id, member_id, applies_to, file_type FROM sn_group.member_file "
                + "ORDER BY active DESC, uploaded_at DESC, id DESC")) {
            String key = toLong(row.get("member_id")) + ":" + asString(row.get("applies_to"))
                + ":" + asString(row.get("file_type"));
            out.putIfAbsent(key, toLong(row.get("id")));
        }
        return out;
    }

    private static Long resolveStaffIdOrSystem(String raw, Map<Long, Long> byLeg, Map<String, Long> byCode) {
        Long resolved = resolveStaffId(raw, raw, byLeg, byCode);
        return resolved != null ? resolved : SystemUser.ID;
    }

    static String resolveOwner(String rawOwner, String rawFileType) {
        if (rawOwner != null && !rawOwner.isBlank()) {
            String u = rawOwner.trim().toUpperCase(Locale.ROOT);
            if (u.contains("NOMINEE")) {
                return "NOMINEE";
            }
            return "MEMBER";
        }
        if (rawFileType != null && rawFileType.trim().toUpperCase(Locale.ROOT).contains("NOMINEE")) {
            return "NOMINEE";
        }
        return "MEMBER";
    }

    /** Rule 12 member / nominee map (legacy {@code FileType}); {@code null} (unknown or blank) means skip and list (rule 15). */
    static String mapGroupFileType(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return switch (raw.trim().toUpperCase(Locale.ROOT)) {
            case "MEMBER_PHOTO", "NOMINEE_PHOTO" -> "PHOTO";
            case "MEMBER_AADHAR", "NOMINEE_AADHAR" -> "AADHAAR";
            case "MEMBER_PAN", "NOMINEE_PAN" -> "PAN";
            case "MEMBER_OTHER", "NOMINEE_OTHER" -> "OTHER";
            default -> null;
        };
    }

    static String mapDocStatus(String raw) {
        if (raw == null || raw.isBlank()) {
            return "PENDING";
        }
        String u = raw.trim().toUpperCase(Locale.ROOT);
        if ("VERIFIED".equals(u) || "OK".equals(u) || "APPROVED".equals(u)) {
            return "OK";
        }
        if ("REJECTED".equals(u)) {
            return "REJECTED";
        }
        return "PENDING";
    }

    private static Timestamp coalesceTs(Timestamp a, Timestamp b) {
        return a != null ? a : b;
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

    record NomineeRef(Long nomineeId, Long memberId) {
    }

    record GroupAppRef(Long appId, Long memberId) {
    }

    record GroupFileTask(
        String codedKey,
        FileCategory category,
        Long memberId,
        Long nomineeId,
        String appliesTo,
        String targetFileType,
        String migratedFrom,
        String rawUrl,
        String rawFileName,
        Timestamp uploadedAt
    ) {
    }

    record LoanDocResult(int linked, int existing, int unmatched) {
    }
}
