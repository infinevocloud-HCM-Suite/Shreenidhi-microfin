package com.shreenidhi.microfin.business.migration;

import static com.shreenidhi.microfin.business.migration.MigrationJdbcSupport.asNullableBigDecimal;
import static com.shreenidhi.microfin.business.migration.MigrationJdbcSupport.asNullableRate;
import static com.shreenidhi.microfin.business.migration.MigrationJdbcSupport.asString;
import static com.shreenidhi.microfin.business.migration.MigrationJdbcSupport.normalizeAadhaar;
import static com.shreenidhi.microfin.business.migration.MigrationJdbcSupport.normalizePaymentMode;
import static com.shreenidhi.microfin.business.migration.MigrationJdbcSupport.normalizePhone;
import static com.shreenidhi.microfin.business.migration.MigrationJdbcSupport.toBit;
import static com.shreenidhi.microfin.business.migration.MigrationJdbcSupport.toLocalDate;
import static com.shreenidhi.microfin.business.migration.MigrationJdbcSupport.toLong;
import static com.shreenidhi.microfin.business.migration.MigrationJdbcSupport.toNullableInt;
import static com.shreenidhi.microfin.business.migration.MigrationJdbcSupport.trimMax;

import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.core.products.ProductCatalog.ProductTerms;
import com.shreenidhi.microfin.ledger.domain.PaymentMode;
import com.shreenidhi.microfin.ledger.domain.RateBasis;
import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.HashMap;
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
 * Copies legacy business applications, guarantors, document/tele/shop verifications, and processing fees
 * into the T-34 and T-54 target tables (T-45 rule 16).
 */
@Component
@Profile("migration")
@RequiredArgsConstructor
class BusinessStageCopier {

    private final JdbcTemplate jdbc;
    private final MigrationJdbcSupport support;

    Long upsertApplicationAndStages(
        Long runId,
        long legacyAppId,
        String legacyKey,
        Map<String, Object> app,
        Map<String, Object> sched,
        boolean isDisbursed,
        Long targetCustomerId,
        Long targetBranchId,
        String branchCode,
        Long productId,
        ProductTerms productTerms,
        StageColumns cols
    ) {
        String migStr = String.valueOf(legacyAppId);
        List<Long> existingIds = jdbc.queryForList(
            "SELECT id FROM sn_business.loan_application WHERE migrated_from = ? LIMIT 1",
            Long.class, migStr);

        Long targetAppId;
        String currentStage;
        LocalDate appliedOn;

        if (!existingIds.isEmpty()) {
            targetAppId = existingIds.get(0);
            Map<String, Object> existing = jdbc.queryForMap(
                "SELECT current_stage, applied_on FROM sn_business.loan_application WHERE id = ?", targetAppId);
            currentStage = asString(existing.get("current_stage"));
            appliedOn = toLocalDate(existing.get("applied_on"));
        } else {
            BigDecimal requested = asNullableBigDecimal(app.get("loan_amount"));
            if (requested == null || requested.compareTo(BigDecimal.ZERO) <= 0) {
                support.recordDiff(runId, "BUSINESS", "APP_PREREQ_MISSING", legacyKey,
                    "loan_amount", "MISSING_OR_ZERO", "SKIPPED", "MISSING_AMOUNT");
                return null;
            }
            appliedOn = toLocalDate(app.get("submission_date"));
            if (appliedOn == null) {
                support.recordDiff(runId, "BUSINESS", "APP_PREREQ_MISSING", legacyKey,
                    "submission_date", "MISSING", "SKIPPED", "MISSING_DATE");
                return null;
            }
            BigDecimal rate = resolveRate(sched, app);
            if (rate == null || rate.compareTo(BigDecimal.ZERO) <= 0) {
                support.recordDiff(runId, "BUSINESS", "APP_PREREQ_MISSING", legacyKey,
                    "interest_rate", "MISSING", "SKIPPED", "MISSING_RATE");
                return null;
            }
            RateBasis rateBasis = resolveRateBasis(sched, app);
            if (rateBasis == null) {
                support.recordDiff(runId, "BUSINESS", "APP_PREREQ_MISSING", legacyKey,
                    "interest_basis", "MISSING", "SKIPPED", "MISSING_RATE_BASIS");
                return null;
            }
            Integer tenure = resolveTenure(sched, app);
            if (tenure == null || tenure < 1) {
                support.recordDiff(runId, "BUSINESS", "APP_PREREQ_MISSING", legacyKey,
                    "tenure_months", "MISSING", "SKIPPED", "MISSING_TENURE");
                return null;
            }

            BigDecimal sanctioned = isDisbursed ? requested : null;
            currentStage = normalizeStageCode(asString(app.get("current_stage")), isDisbursed);
            String stageStatus = normalizeStageStatus(asString(app.get("stage_status")), isDisbursed);
            String appStatus = resolveApplicationStatus(
                asString(app.get("current_stage")), asString(app.get("stage_status")), isDisbursed);
            String appNumber = trimMax("APP-" + branchCode + "-" + String.format("%06d", legacyAppId), 30);

            jdbc.update(
                "INSERT INTO sn_business.loan_application "
                    + "(application_number, customer_id, branch_id, product_id, requested_amount, sanctioned_amount, "
                    + "interest_rate, rate_basis, interest_method, repayment_frequency, tenure_months, loan_purpose, "
                    + "existing_loan_amount, shop_address, current_stage, stage_status, status, rejection_reason, "
                    + "applied_on, migrated_from, created_at, created_by) "
                    + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'FLAT', 'DAILY', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NOW(3), ?)",
                appNumber, targetCustomerId, targetBranchId, productId, requested, sanctioned,
                rate, rateBasis.name(), tenure, trimMax(asString(app.get("loan_purpose")), 200),
                asNullableBigDecimal(app.get("existing_loan_amount")),
                trimMax(asString(app.get("business_address")), 500),
                currentStage, stageStatus, appStatus, trimMax(asString(app.get("rejection_reason")), 500),
                Date.valueOf(appliedOn), migStr, SystemUser.ID
            );
            targetAppId = jdbc.queryForObject(
                "SELECT id FROM sn_business.loan_application WHERE migrated_from = ?", Long.class, migStr);
            support.upsertIdMap("BUSINESS_APP", legacyAppId, appNumber, "sn_business", "loan_application", targetAppId);
        }

        Map<Integer, Long> guarantorIds = copyGuarantors(runId, legacyAppId, legacyKey, targetAppId);
        copyDocumentVerification(targetAppId, currentStage, appliedOn, isDisbursed);
        copyTeleVerifications(runId, legacyAppId, legacyKey, targetAppId, targetCustomerId, guarantorIds, appliedOn);
        copyShopVerifications(runId, legacyAppId, legacyKey, targetAppId, appliedOn);
        copyProcessingFee(runId, legacyAppId, legacyKey, targetAppId, appliedOn, productTerms, cols);
        return targetAppId;
    }

    private Map<Integer, Long> copyGuarantors(Long runId, long legacyAppId, String legacyKey, Long targetAppId) {
        List<Map<String, Object>> existing = jdbc.queryForList(
            "SELECT id, seq_no FROM sn_business.guarantor WHERE application_id = ? AND active = 1 ORDER BY seq_no",
            targetAppId);
        if (!existing.isEmpty()) {
            Map<Integer, Long> map = new HashMap<>();
            for (Map<String, Object> r : existing) {
                map.put(toNullableInt(r.get("seq_no")), toLong(r.get("id")));
            }
            return map;
        }

        List<Map<String, Object>> rows = jdbc.queryForList(
            "SELECT id, aadhar, business, name, phone, relation FROM sn_legacy.guarantors "
                + "WHERE loan_application_id = ? ORDER BY id",
            legacyAppId);
        Map<Integer, Long> result = new HashMap<>();
        Set<String> seenAadhaar = new HashSet<>();
        int seq = 0;
        for (Map<String, Object> g : rows) {
            if (seq >= 2) {
                support.recordDiff(runId, "BUSINESS", "GUARANTOR_HYGIENE", legacyKey,
                    "extra_guarantor", "G-" + g.get("id"), "SKIPPED", "MAX_TWO_GUARANTORS");
                continue;
            }
            String name = trimMax(asString(g.get("name")), 150);
            String phone = normalizePhone(asString(g.get("phone")));
            String aadhaar = normalizeAadhaar(asString(g.get("aadhar")));
            if (name == null || phone == null || aadhaar == null || !seenAadhaar.add(aadhaar)) {
                support.recordDiff(runId, "BUSINESS", "GUARANTOR_HYGIENE", legacyKey,
                    "guarantor", "G-" + g.get("id"), "SKIPPED", "INVALID_OR_DUPLICATE_GUARANTOR");
                continue;
            }
            seq++;
            String relation = trimMax(asString(g.get("relation")), 40);
            if (relation == null) {
                relation = "OTHER";
            }
            jdbc.update(
                "INSERT INTO sn_business.guarantor "
                    + "(application_id, seq_no, name, phone, aadhaar_number, relation, occupation, active, created_at, created_by) "
                    + "VALUES (?, ?, ?, ?, ?, ?, ?, 1, NOW(3), ?)",
                targetAppId, seq, name, phone, aadhaar, relation,
                trimMax(asString(g.get("business")), 100), SystemUser.ID
            );
            Long gId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
            result.put(seq, gId);
        }
        return result;
    }

    private void copyDocumentVerification(
        Long targetAppId,
        String currentStage,
        LocalDate appliedOn,
        boolean isDisbursed
    ) {
        if (!isDisbursed && (currentStage == null || "APPLY".equals(currentStage) || "DOCUMENTS".equals(currentStage))) {
            return;
        }
        Integer count = jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_business.document_verification WHERE application_id = ?",
            Integer.class, targetAppId);
        if (count != null && count > 0) {
            return;
        }
        jdbc.update(
            "INSERT INTO sn_business.document_verification "
                + "(application_id, round_no, result, remarks, verified_by, verified_on, verified_at, created_at, created_by) "
                + "VALUES (?, 1, 'APPROVED', 'Migrated document stage', ?, ?, ?, NOW(3), ?)",
            targetAppId, SystemUser.ID, Date.valueOf(appliedOn),
            Timestamp.valueOf(appliedOn.atStartOfDay()), SystemUser.ID
        );
    }

    private void copyTeleVerifications(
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
            LocalDate callDate = toLocalDate(tv.get("verification_date"));
            if (callDate == null) {
                callDate = appliedOn;
            }
            if (tv.get("applicant_overall_status") != null) {
                if (applicantPhone == null) {
                    support.recordDiff(runId, "BUSINESS", "TELE_VERIF_SKIPPED", legacyKey,
                        "applicant_phone", "TV-" + tv.get("id"), "SKIPPED", "MISSING_PHONE");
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
                        "guarantor1", "TV-" + tv.get("id"), "SKIPPED", "MISSING_GUARANTOR_OR_PHONE");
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
                        "guarantor2", "TV-" + tv.get("id"), "SKIPPED", "MISSING_GUARANTOR_OR_PHONE");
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

    private void copyShopVerifications(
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

    private void copyProcessingFee(
        Long runId,
        long legacyAppId,
        String legacyKey,
        Long targetAppId,
        LocalDate appliedOn,
        ProductTerms productTerms,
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
        BigDecimal feePct = asNullableRate(fee.get("fee_percent"));
        if (feePct == null || feePct.compareTo(BigDecimal.ZERO) < 0) {
            feePct = productTerms.processingFeePercent();
        }
        BigDecimal amountPaid = asNullableBigDecimal(fee.get("amount_paid"));
        if (amountPaid == null || amountPaid.compareTo(BigDecimal.ZERO) < 0) {
            amountPaid = BigDecimal.ZERO;
        }
        BigDecimal feeAmt = asNullableBigDecimal(fee.get("calculated_fee"));
        if (feeAmt == null || feeAmt.compareTo(BigDecimal.ZERO) < 0) {
            feeAmt = amountPaid;
        }
        LocalDate paidOn = cols.feeHasPaidDate() ? toLocalDate(fee.get("paid_date")) : null;
        if (paidOn == null) {
            paidOn = appliedOn;
        }
        PaymentMode mode = cols.feeHasPaymentMethod()
            ? normalizePaymentMode(asString(fee.get("payment_method")))
            : PaymentMode.CASH;
        String status = amountPaid.compareTo(BigDecimal.ZERO) > 0 ? "PAID" : "DUE";

        jdbc.update(
            "INSERT INTO sn_business.processing_fee "
                + "(application_id, fee_percent, fee_amount, gst_amount, status, amount_paid, paid_on, "
                + "payment_mode, migrated_from, created_at, created_by) "
                + "VALUES (?, ?, ?, 0.00, ?, ?, ?, ?, ?, NOW(3), ?)",
            targetAppId, feePct, feeAmt, status, amountPaid,
            "PAID".equals(status) ? Date.valueOf(paidOn) : null,
            "PAID".equals(status) ? mode.name() : null,
            String.valueOf(fee.get("id")), SystemUser.ID
        );
    }

    StageColumns probeStageColumns() {
        return new StageColumns(
            support.columnExists("sn_legacy", "processing_fee_records", "payment_method"),
            support.columnExists("sn_legacy", "processing_fee_records", "paid_date")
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

    static BigDecimal resolveRate(Map<String, Object> sched, Map<String, Object> app) {
        BigDecimal candidate = sched != null ? asNullableRate(sched.get("interest_rate_input")) : null;
        if (candidate == null || candidate.compareTo(BigDecimal.ZERO) <= 0) {
            candidate = asNullableRate(app.get("interest_rate"));
        }
        if (candidate == null || candidate.compareTo(BigDecimal.ZERO) <= 0) {
            candidate = sched != null ? asNullableRate(sched.get("interest_rate")) : null;
        }
        return (candidate != null && candidate.compareTo(BigDecimal.ZERO) > 0) ? candidate : null;
    }

    static RateBasis resolveRateBasis(Map<String, Object> sched, Map<String, Object> app) {
        String raw = sched != null ? asString(sched.get("interest_basis")) : null;
        if (raw == null || raw.isBlank()) {
            raw = asString(app.get("interest_basis"));
        }
        if (raw != null && !raw.isBlank()) {
            String upper = raw.trim().toUpperCase(Locale.ROOT);
            if ("ANNUAL".equals(upper)) {
                return RateBasis.ANNUAL;
            }
            if ("MONTHLY".equals(upper)) {
                return RateBasis.MONTHLY;
            }
        }
        boolean hasSchedInput = sched != null && asNullableRate(sched.get("interest_rate_input")) != null;
        boolean hasAppRate = asNullableRate(app.get("interest_rate")) != null;
        if (!hasSchedInput && !hasAppRate && sched != null && asNullableRate(sched.get("interest_rate")) != null) {
            return RateBasis.ANNUAL;
        }
        return null;
    }

    static Integer resolveTenure(Map<String, Object> sched, Map<String, Object> app) {
        Integer t = sched != null ? toNullableInt(sched.get("tenure")) : null;
        if (t == null || t < 1) {
            t = toNullableInt(app.get("tenure_months"));
        }
        return (t != null && t >= 1) ? t : null;
    }

    private static String normalizeStageCode(String raw, boolean isDisbursed) {
        if (isDisbursed) {
            return "DISBURSEMENT";
        }
        if (raw == null || raw.isBlank()) {
            return "APPLY";
        }
        String u = raw.trim().toUpperCase(Locale.ROOT);
        if (u.contains("DISBURS")) return "DISBURSEMENT";
        if (u.contains("FEE")) return "PROCESSING_FEE";
        if (u.contains("SHOP")) return "SHOP_VERIFICATION";
        if (u.contains("TELE")) return "TELE_VERIFICATION";
        if (u.contains("DOC")) return "DOCUMENTS";
        return "APPLY";
    }

    private static String normalizeStageStatus(String raw, boolean isDisbursed) {
        if (isDisbursed) {
            return "DONE";
        }
        if (raw == null || raw.isBlank()) {
            return "PENDING";
        }
        return switch (raw.trim().toUpperCase(Locale.ROOT)) {
            case "DONE", "APPROVED", "COMPLETED" -> "DONE";
            case "SENT_BACK" -> "SENT_BACK";
            case "FAILED", "REJECTED" -> "FAILED";
            default -> "PENDING";
        };
    }

    private static String resolveApplicationStatus(String rawStage, String rawStageStatus, boolean isDisbursed) {
        if (isDisbursed) {
            return "DISBURSED";
        }
        String st = String.valueOf(rawStageStatus).trim().toUpperCase(Locale.ROOT);
        if ("REJECTED".equals(st) || "FAILED".equals(st)) {
            return "REJECTED";
        }
        if ("APPROVED".equals(st) && String.valueOf(rawStage).toUpperCase(Locale.ROOT).contains("APPROV")) {
            return "APPROVED";
        }
        return "IN_PROGRESS";
    }

    record StageColumns(boolean feeHasPaymentMethod, boolean feeHasPaidDate) {
    }
}
