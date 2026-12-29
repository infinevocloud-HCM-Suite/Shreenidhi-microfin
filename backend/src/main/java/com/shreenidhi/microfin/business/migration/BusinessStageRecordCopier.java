package com.shreenidhi.microfin.business.migration;

import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.asNullableBigDecimal;
import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.asNullableRate;
import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.asString;
import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.normalizePhone;
import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.toBit;
import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.toLocalDate;
import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.trimMax;
import static com.shreenidhi.microfin.ledger.migration.LedgerMigrationHelper.normalizePaymentMode;

import com.shreenidhi.microfin.business.migration.BusinessStageCopier.StageColumns;
import com.shreenidhi.microfin.common.migration.MigrationJdbcSupport;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.ledger.domain.PaymentMode;
import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Copies the T-54 pipeline records of one application: tele-verification calls, shop-visit rounds and the
 * latest processing-fee row (T-45 rule 16, T-54 §5). A missing fee figure skips the row and lists it; a missing
 * call or visit date is listed as {@code DATE_DEFAULTED} so the owner can decide (rule 9).
 */
@Component
@Profile("migration")
@RequiredArgsConstructor
class BusinessStageRecordCopier {

    private final JdbcTemplate jdbc;
    private final MigrationJdbcSupport support;

    void copyTeleVerifications(
        Long runId,
        long legacyAppId,
        String legacyKey,
        Long targetAppId,
        Long targetCustomerId,
        Map<Integer, Long> guarantorIds,
        LocalDate appliedOn
    ) {
        Integer count = jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_business.tele_verification WHERE application_id = ?",
            Integer.class, targetAppId);
        if (count != null && count > 0) {
            return;
        }
        List<Map<String, Object>> tvRows = jdbc.queryForList(
            "SELECT id, applicant_overall_status, applicant_overall_remarks, "
                + "guarantor1_overall_status, guarantor1_overall_remarks, "
                + "guarantor2_overall_status, guarantor2_overall_remarks, verification_date "
                + "FROM sn_legacy.televerification_records WHERE loan_application_id = ? ORDER BY verification_date, id",
            legacyAppId);
        if (tvRows.isEmpty()) {
            return;
        }
        String applicantPhone = queryPhone("SELECT phone FROM sn_business.customer WHERE id = ?", targetCustomerId);
        int appAttempt = 0;
        int g1Attempt = 0;
        int g2Attempt = 0;
        for (Map<String, Object> tv : tvRows) {
            String tvKey = "TV-" + tv.get("id");
            LocalDate callDate = toLocalDate(tv.get("verification_date"));
            if (callDate == null) {
                support.recordDiff(runId, "BUSINESS", "TELE_VERIF_DATE", legacyKey,
                    "call_date", tvKey, "APPLIED_ON", "DATE_DEFAULTED");
                callDate = appliedOn;
            }
            if (tv.get("applicant_overall_status") != null) {
                if (applicantPhone == null) {
                    support.recordDiff(runId, "BUSINESS", "TELE_VERIF_SKIPPED", legacyKey,
                        "applicant_phone", tvKey, "SKIPPED", "MISSING_PHONE");
                } else {
                    appAttempt++;
                    insertTeleRow(targetAppId, "APPLICANT", null, applicantPhone, appAttempt, callDate,
                        asString(tv.get("applicant_overall_status")), asString(tv.get("applicant_overall_remarks")));
                }
            }
            if (tv.get("guarantor1_overall_status") != null) {
                Long g1Id = guarantorIds.get(1);
                String g1Phone = g1Id == null ? null : queryPhone("SELECT phone FROM sn_business.guarantor WHERE id = ?", g1Id);
                if (g1Id == null || g1Phone == null) {
                    support.recordDiff(runId, "BUSINESS", "TELE_VERIF_SKIPPED", legacyKey,
                        "guarantor1", tvKey, "SKIPPED", "MISSING_GUARANTOR_OR_PHONE");
                } else {
                    g1Attempt++;
                    insertTeleRow(targetAppId, "GUARANTOR_1", g1Id, g1Phone, g1Attempt, callDate,
                        asString(tv.get("guarantor1_overall_status")), asString(tv.get("guarantor1_overall_remarks")));
                }
            }
            if (tv.get("guarantor2_overall_status") != null) {
                Long g2Id = guarantorIds.get(2);
                String g2Phone = g2Id == null ? null : queryPhone("SELECT phone FROM sn_business.guarantor WHERE id = ?", g2Id);
                if (g2Id == null || g2Phone == null) {
                    support.recordDiff(runId, "BUSINESS", "TELE_VERIF_SKIPPED", legacyKey,
                        "guarantor2", tvKey, "SKIPPED", "MISSING_GUARANTOR_OR_PHONE");
                } else {
                    g2Attempt++;
                    insertTeleRow(targetAppId, "GUARANTOR_2", g2Id, g2Phone, g2Attempt, callDate,
                        asString(tv.get("guarantor2_overall_status")), asString(tv.get("guarantor2_overall_remarks")));
                }
            }
        }
    }

    private void insertTeleRow(
        Long targetAppId,
        String person,
        Long guarantorId,
        String phoneCalled,
        int attemptNo,
        LocalDate callDate,
        String rawStatus,
        String rawRemarks
    ) {
        String result = switch (String.valueOf(rawStatus).trim().toUpperCase(Locale.ROOT)) {
            case "VERIFIED", "APPROVED", "OK" -> "VERIFIED";
            case "UNREACHABLE", "NO_RESPONSE" -> "UNREACHABLE";
            case "REFUSED", "REJECTED" -> "REFUSED";
            case "CALL_BACK", "CALLBACK" -> "CALL_BACK";
            default -> "NOT_VERIFIED";
        };
        Date nextCallOn = ("UNREACHABLE".equals(result) || "CALL_BACK".equals(result))
            ? Date.valueOf(callDate.plusDays(1))
            : null;
        jdbc.update(
            "INSERT INTO sn_business.tele_verification "
                + "(application_id, person, guarantor_id, phone_called, attempt_no, call_date, called_at, called_by, "
                + "result, next_call_on, remarks, created_at, created_by) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NOW(3), ?)",
            targetAppId, person, guarantorId, phoneCalled, attemptNo, Date.valueOf(callDate),
            Timestamp.valueOf(callDate.atStartOfDay()), SystemUser.ID, result, nextCallOn,
            trimMax(rawRemarks, 500), SystemUser.ID
        );
    }

    void copyShopVerifications(
        Long runId,
        long legacyAppId,
        String legacyKey,
        Long targetAppId,
        LocalDate appliedOn
    ) {
        List<Map<String, Object>> svRows = jdbc.queryForList(
            "SELECT id, shop_address_verified, business_activity_verified, shop_existence_verified, "
                + "overall_status, remarks, verification_date "
                + "FROM sn_legacy.shop_verification_records WHERE loan_application_id = ? ORDER BY verification_date, id",
            legacyAppId);
        int roundNo = 0;
        for (Map<String, Object> sv : svRows) {
            roundNo++;
            String migId = String.valueOf(sv.get("id"));
            Integer exists = jdbc.queryForObject(
                "SELECT COUNT(*) FROM sn_business.shop_verification WHERE migrated_from = ?",
                Integer.class, migId);
            if (exists != null && exists > 0) {
                continue;
            }
            LocalDate visitDate = toLocalDate(sv.get("verification_date"));
            if (visitDate == null) {
                support.recordDiff(runId, "BUSINESS", "SHOP_VERIF_DATE", legacyKey,
                    "visit_date", "SV-" + migId, "APPLIED_ON", "DATE_DEFAULTED");
                visitDate = appliedOn;
            }
            String rawStatus = String.valueOf(sv.get("overall_status")).trim().toUpperCase(Locale.ROOT);
            boolean approved = rawStatus.isEmpty() || "VERIFIED".equals(rawStatus) || "APPROVED".equals(rawStatus);
            String result = approved ? "APPROVED" : "REJECTED";
            String rejectCause = approved ? null : mapShopRejectCause(rawStatus);
            String rawRemarks = asString(sv.get("remarks"));
            if (rawRemarks != null && rawRemarks.trim().length() > 500) {
                support.recordDiff(runId, "BUSINESS", "SHOP_VERIF_TRUNCATED", legacyKey,
                    "remarks", "SV-" + migId, "TRUNCATED_500", "REMARKS_CLIPPED");
            }
            String remarks = trimMax(rawRemarks, 500);
            if (remarks == null) {
                remarks = "Migrated shop visit";
            }
            jdbc.update(
                "INSERT INTO sn_business.shop_verification "
                    + "(application_id, round_no, visit_date, visited_by, visited_at, address_verified, "
                    + "activity_verified, existence_verified, result, reject_cause, remarks, migrated_from, "
                    + "created_at, created_by) "
                    + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NOW(3), ?)",
                targetAppId, roundNo, Date.valueOf(visitDate), SystemUser.ID,
                Timestamp.valueOf(visitDate.atStartOfDay()),
                toBit(sv.get("shop_address_verified")),
                toBit(sv.get("business_activity_verified")),
                toBit(sv.get("shop_existence_verified")),
                result, rejectCause, remarks, migId, SystemUser.ID
            );
        }
    }

    void copyProcessingFee(
        Long runId,
        long legacyAppId,
        String legacyKey,
        Long targetAppId,
        LocalDate appliedOn,
        StageColumns cols
    ) {
        Integer exists = jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_business.processing_fee WHERE application_id = ?",
            Integer.class, targetAppId);
        if (exists != null && exists > 0) {
            return;
        }
        String extraCols = (cols.feeHasPaymentMethod() ? ", payment_method" : "")
            + (cols.feeHasPaidDate() ? ", paid_date" : "");
        List<Map<String, Object>> feeRows = jdbc.queryForList(
            "SELECT id, fee_percent, calculated_fee, amount_paid" + extraCols
                + " FROM sn_legacy.processing_fee_records WHERE loan_application_id = ? ORDER BY id DESC",
            legacyAppId);
        if (feeRows.isEmpty()) {
            return;
        }
        for (int i = 1; i < feeRows.size(); i++) {
            support.recordDiff(runId, "BUSINESS", "PROCESSING_FEE_EXTRA", legacyKey,
                "fee_row", "FEE-" + feeRows.get(i).get("id"), "IGNORED", "SUPERSEDED_BY_LATEST");
        }
        Map<String, Object> fee = feeRows.get(0);
        String feeKey = "FEE-" + fee.get("id");
        // Rule 9: a fee percent or amount is never guessed from the product; the row is skipped and listed.
        BigDecimal feePct = asNullableRate(fee.get("fee_percent"));
        if (feePct == null || feePct.compareTo(BigDecimal.ZERO) < 0) {
            support.recordDiff(runId, "BUSINESS", "PROCESSING_FEE_SKIPPED", legacyKey,
                "fee_percent", feeKey, "SKIPPED", "FEE_PERCENT_MISSING");
            return;
        }
        BigDecimal feeAmt = asNullableBigDecimal(fee.get("calculated_fee"));
        if (feeAmt == null || feeAmt.compareTo(BigDecimal.ZERO) < 0) {
            support.recordDiff(runId, "BUSINESS", "PROCESSING_FEE_SKIPPED", legacyKey,
                "calculated_fee", feeKey, "SKIPPED", "FEE_AMOUNT_MISSING");
            return;
        }
        BigDecimal amountPaid = asNullableBigDecimal(fee.get("amount_paid"));
        if (amountPaid == null || amountPaid.compareTo(BigDecimal.ZERO) < 0) {
            amountPaid = BigDecimal.ZERO;
        }
        String status = amountPaid.compareTo(BigDecimal.ZERO) > 0 ? "PAID" : "DUE";
        LocalDate paidOn = null;
        PaymentMode mode = null;
        if ("PAID".equals(status)) {
            paidOn = cols.feeHasPaidDate() ? toLocalDate(fee.get("paid_date")) : null;
            if (paidOn == null) {
                support.recordDiff(runId, "BUSINESS", "PROCESSING_FEE_DATE", legacyKey,
                    "paid_on", feeKey, "APPLIED_ON", "DATE_DEFAULTED");
                paidOn = appliedOn;
            }
            String rawMode = cols.feeHasPaymentMethod() ? asString(fee.get("payment_method")) : null;
            if (rawMode == null || rawMode.isBlank()) {
                support.recordDiff(runId, "BUSINESS", "PROCESSING_FEE_MODE", legacyKey,
                    "payment_mode", feeKey, "CASH", "MODE_DEFAULTED");
            }
            mode = normalizePaymentMode(rawMode);
        }
        jdbc.update(
            "INSERT INTO sn_business.processing_fee "
                + "(application_id, fee_percent, fee_amount, gst_amount, status, amount_paid, paid_on, "
                + "payment_mode, migrated_from, created_at, created_by) "
                + "VALUES (?, ?, ?, 0.00, ?, ?, ?, ?, ?, NOW(3), ?)",
            targetAppId, feePct, feeAmt, status, amountPaid,
            paidOn != null ? Date.valueOf(paidOn) : null,
            mode != null ? mode.name() : null,
            String.valueOf(fee.get("id")), SystemUser.ID
        );
    }

    private String queryPhone(String sql, Long id) {
        List<String> list = jdbc.queryForList(sql, String.class, id);
        return list.isEmpty() ? null : normalizePhone(list.get(0));
    }

    private static String mapShopRejectCause(String rawStatus) {
        if (rawStatus.contains("NOT_FOUND") || rawStatus.contains("NOT FOUND")) {
            return "SHOP_NOT_FOUND";
        }
        if (rawStatus.contains("CLOSED")) {
            return "BUSINESS_CLOSED";
        }
        return "NOT_VERIFIED";
    }
}
