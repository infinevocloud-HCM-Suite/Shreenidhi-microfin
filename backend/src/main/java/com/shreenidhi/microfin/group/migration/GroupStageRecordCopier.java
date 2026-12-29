package com.shreenidhi.microfin.group.migration;

import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.asNullableBigDecimal;
import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.asNullableRate;
import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.asString;
import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.normalizePhone;
import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.toLocalDate;
import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.trimMax;
import static com.shreenidhi.microfin.ledger.migration.LedgerMigrationHelper.normalizePaymentMode;

import com.shreenidhi.microfin.common.migration.MigrationJdbcSupport;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.ledger.domain.PaymentMode;
import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Copies the T-54 pipeline records of one group application: {@code tele_verification} calls and the
 * latest {@code processing_fee} row (including {@code member_loans.miscellenous_fee}, T-14 rule 12).
 */
@Component
@Profile("migration")
@RequiredArgsConstructor
class GroupStageRecordCopier {

    private final JdbcTemplate jdbc;
    private final MigrationJdbcSupport support;

    void copyTeleVerifications(
        Long runId,
        String legacyKey,
        String loanCode,
        Long targetAppId,
        Long targetMemberId,
        LocalDate appliedOn,
        GroupLoanColumns cols,
        Map<Long, Long> userMapByLegacyId,
        Map<String, Long> userMapByCode
    ) {
        if (!cols.teleTableExists()) {
            return;
        }
        Integer existing = jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_group.tele_verification WHERE application_id = ?", Integer.class, targetAppId);
        if (existing != null && existing > 0) {
            return;
        }
        List<String> tvCols = cols.teleColumns();
        String dateCol = pickFirst(tvCols, "call_date", "verification_date", "verified_at", "created_at");
        String statusCol = pickFirst(tvCols, "call_status", "status");
        String resultCol = pickFirst(tvCols, "result", "verification_result");
        String byCol = pickFirst(tvCols, "called_by", "verified_by", "created_by");
        String nextCol = pickFirst(tvCols, "reschedule_date", "next_call_on");
        String remarksCol = pickFirst(tvCols, "remarks", "reason");

        String sql = "SELECT id"
            + (dateCol != null ? ", " + dateCol + " AS call_dt" : ", NULL AS call_dt")
            + (statusCol != null ? ", " + statusCol + " AS call_st" : ", NULL AS call_st")
            + (resultCol != null ? ", " + resultCol + " AS verif_res" : ", NULL AS verif_res")
            + (byCol != null ? ", " + byCol + " AS by_user" : ", NULL AS by_user")
            + (nextCol != null ? ", " + nextCol + " AS next_dt" : ", NULL AS next_dt")
            + (remarksCol != null ? ", " + remarksCol + " AS rmks" : ", NULL AS rmks")
            + " FROM sn_legacy.loan_televerification WHERE member_loan_id = ? ORDER BY id";

        List<Map<String, Object>> rows = jdbc.queryForList(sql, loanCode);
        if (rows.isEmpty()) {
            return;
        }
        List<String> phones = jdbc.queryForList("SELECT phone FROM sn_group.member WHERE id = ?", String.class, targetMemberId);
        String memberPhone = phones.isEmpty() ? null : normalizePhone(phones.get(0));

        int attemptNo = 0;
        for (Map<String, Object> r : rows) {
            attemptNo++;
            String tvKey = "TV-" + r.get("id");
            LocalDate callDate = toLocalDate(r.get("call_dt"));
            if (callDate == null) {
                support.recordDiff(runId, "GROUP", "TELE_VERIF_DATE", legacyKey,
                    "call_date", tvKey, "APPLIED_ON", "DATE_DEFAULTED");
                callDate = appliedOn;
            }
            Long calledBy = support.resolveStaffOrList(runId, "GROUP", legacyKey, "tele_called_by",
                asString(r.get("by_user")), null, userMapByLegacyId, userMapByCode);
            String mappedResult = mapTeleResult(asString(r.get("call_st")), asString(r.get("verif_res")));
            LocalDate nextCallOn = toLocalDate(r.get("next_dt"));
            jdbc.update(
                "INSERT INTO sn_group.tele_verification "
                    + "(application_id, person, phone_called, attempt_no, call_date, called_at, called_by, "
                    + "result, next_call_on, remarks, migrated_from, created_at, created_by) "
                    + "VALUES (?, 'MEMBER', ?, ?, ?, ?, ?, ?, ?, ?, ?, NOW(3), ?)",
                targetAppId, memberPhone, attemptNo, Date.valueOf(callDate),
                Timestamp.valueOf(callDate.atStartOfDay()), calledBy, mappedResult,
                nextCallOn != null ? Date.valueOf(nextCallOn) : null,
                trimMax(asString(r.get("rmks")), 500), String.valueOf(r.get("id")), SystemUser.ID
            );
        }
    }

    void copyProcessingFee(
        Long runId,
        String legacyKey,
        String loanCode,
        Long targetAppId,
        Map<String, Object> ml,
        LocalDate appliedOn,
        GroupLoanColumns cols,
        Map<Long, Long> userMapByLegacyId,
        Map<String, Long> userMapByCode
    ) {
        if (!cols.feeTableExists()) {
            return;
        }
        Integer existing = jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_group.processing_fee WHERE application_id = ?", Integer.class, targetAppId);
        if (existing != null && existing > 0) {
            return;
        }
        List<String> fCols = cols.feeColumns();
        String pctCol = pickFirst(fCols, "processing_fee", "fee_percent", "processing_fee_percent");
        String amtCol = pickFirst(fCols, "fee_amount", "calculated_fee", "amount");
        String paidCol = pickFirst(fCols, "fee_amount_received", "amount_received", "amount_paid", "paid_amount");
        String statusCol = pickFirst(fCols, "payment_status", "status", "fee_status");
        String dateCol = pickFirst(fCols, "paid_date", "paid_on", "updated_at");
        String modeCol = pickFirst(fCols, "payment_mode", "payment_method");
        String refCol = pickFirst(fCols, "payment_reference", "reference_number");
        String collCol = pickFirst(fCols, "collected_by", "updated_by");
        String remCol = pickFirst(fCols, "remarks");

        String sql = "SELECT id"
            + (pctCol != null ? ", " + pctCol + " AS pct" : ", NULL AS pct")
            + (amtCol != null ? ", " + amtCol + " AS amt" : ", NULL AS amt")
            + (paidCol != null ? ", " + paidCol + " AS paid" : ", NULL AS paid")
            + (statusCol != null ? ", " + statusCol + " AS st" : ", NULL AS st")
            + (dateCol != null ? ", " + dateCol + " AS dt" : ", NULL AS dt")
            + (modeCol != null ? ", " + modeCol + " AS md" : ", NULL AS md")
            + (refCol != null ? ", " + refCol + " AS rf" : ", NULL AS rf")
            + (collCol != null ? ", " + collCol + " AS cb" : ", NULL AS cb")
            + (remCol != null ? ", " + remCol + " AS rem" : ", NULL AS rem")
            + " FROM sn_legacy.loan_processing_fee WHERE member_loan_id = ? ORDER BY id DESC";

        List<Map<String, Object>> rows = jdbc.queryForList(sql, loanCode);
        if (rows.isEmpty()) {
            return;
        }
        for (int i = 1; i < rows.size(); i++) {
            support.recordDiff(runId, "GROUP", "PROCESSING_FEE_EXTRA", legacyKey,
                "fee_row", "GFEE-" + rows.get(i).get("id"), "IGNORED", "SUPERSEDED_BY_LATEST");
        }
        Map<String, Object> fee = rows.get(0);
        String feeKey = "GFEE-" + fee.get("id");

        BigDecimal feePct = asNullableRate(fee.get("pct"));
        if (feePct == null || feePct.compareTo(BigDecimal.ZERO) < 0) {
            support.recordDiff(runId, "GROUP", "PROCESSING_FEE_SKIPPED", legacyKey,
                "fee_percent", feeKey, "SKIPPED", "FEE_PERCENT_MISSING");
            return;
        }
        BigDecimal feeAmt = asNullableBigDecimal(fee.get("amt"));
        if (feeAmt == null || feeAmt.compareTo(BigDecimal.ZERO) < 0) {
            support.recordDiff(runId, "GROUP", "PROCESSING_FEE_SKIPPED", legacyKey,
                "fee_amount", feeKey, "SKIPPED", "FEE_AMOUNT_MISSING");
            return;
        }
        BigDecimal amountPaid = asNullableBigDecimal(fee.get("paid"));
        if (amountPaid == null || amountPaid.compareTo(BigDecimal.ZERO) < 0) {
            amountPaid = BigDecimal.ZERO;
        }
        BigDecimal otherFee = asNullableBigDecimal(ml.get("miscellenous_fee"));
        if (otherFee == null || otherFee.compareTo(BigDecimal.ZERO) < 0) {
            otherFee = BigDecimal.ZERO;
        }
        String rawSt = asString(fee.get("st"));
        String status = "WAIVED".equalsIgnoreCase(rawSt)
            ? "WAIVED"
            : ("PAID".equalsIgnoreCase(rawSt) || amountPaid.compareTo(BigDecimal.ZERO) > 0 ? "PAID" : "DUE");
        LocalDate paidOn = null;
        PaymentMode mode = null;
        Long collector = null;
        if ("PAID".equals(status)) {
            paidOn = toLocalDate(fee.get("dt"));
            if (paidOn == null) {
                support.recordDiff(runId, "GROUP", "PROCESSING_FEE_DATE", legacyKey,
                    "paid_on", feeKey, "APPLIED_ON", "DATE_DEFAULTED");
                paidOn = appliedOn;
            }
            String rawMode = asString(fee.get("md"));
            mode = (rawMode != null && !rawMode.isBlank()) ? normalizePaymentMode(rawMode) : null;
            collector = support.resolveStaffOrList(runId, "GROUP", legacyKey, "fee_collected_by",
                asString(fee.get("cb")), null, userMapByLegacyId, userMapByCode);
        }
        jdbc.update(
            "INSERT INTO sn_group.processing_fee "
                + "(application_id, fee_percent, fee_amount, gst_amount, other_fee_amount, status, "
                + "amount_paid, paid_on, payment_mode, payment_reference, collected_by, remarks, "
                + "migrated_from, created_at, created_by) "
                + "VALUES (?, ?, ?, 0.00, ?, ?, ?, ?, ?, ?, ?, ?, ?, NOW(3), ?)",
            targetAppId, feePct, feeAmt, otherFee, status, amountPaid,
            paidOn != null ? Date.valueOf(paidOn) : null,
            mode != null ? mode.name() : null,
            trimMax(asString(fee.get("rf")), 80),
            collector, trimMax(asString(fee.get("rem")), 500),
            String.valueOf(fee.get("id")), SystemUser.ID
        );
    }

    private static String mapTeleResult(String callStatus, String result) {
        String cs = callStatus == null ? "" : callStatus.trim().toUpperCase(Locale.ROOT);
        String rs = result == null ? "" : result.trim().toUpperCase(Locale.ROOT);
        if ("NO_RESPONSE".equals(cs) || "UNREACHABLE".equals(cs) || "UNREACHABLE".equals(rs)) {
            return "UNREACHABLE";
        }
        if ("CALL_BACK".equals(cs) || "CALLBACK".equals(cs) || "CALL_BACK".equals(rs) || "CALLBACK".equals(rs)) {
            return "CALL_BACK";
        }
        if ("FAILED".equals(cs)) {
            return "NOT_VERIFIED";
        }
        if ("REJECTED".equals(rs) || "REFUSED".equals(rs)) {
            return "REFUSED";
        }
        if ("VERIFIED".equals(rs) || "APPROVED".equals(rs) || "OK".equals(rs)) {
            return "VERIFIED";
        }
        return "NOT_VERIFIED";
    }

    static String pickFirst(List<String> available, String... candidates) {
        Set<String> set = new HashSet<>(available);
        for (String c : candidates) {
            if (set.contains(c.toLowerCase(Locale.ROOT))) {
                return c;
            }
        }
        return null;
    }

    record GroupLoanColumns(
        List<String> loanColumns,
        boolean teleTableExists,
        List<String> teleColumns,
        boolean feeTableExists,
        List<String> feeColumns
    ) { }
}
