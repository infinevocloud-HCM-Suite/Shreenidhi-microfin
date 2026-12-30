package com.shreenidhi.microfin.business.migration;

import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.asNullableBigDecimal;
import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.asNullableRate;
import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.asString;
import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.normalizeAadhaar;
import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.normalizePhone;
import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.toLocalDate;
import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.toLong;
import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.toNullableInt;
import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.trimMax;

import com.shreenidhi.microfin.common.migration.MigrationJdbcSupport;

import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.core.products.ProductCatalog.ProductTerms;
import com.shreenidhi.microfin.ledger.domain.RateBasis;
import com.shreenidhi.microfin.ledger.schedule.LegacyFlatInterest;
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
 * Copies legacy business applications and guarantors into the T-34 tables and the document stage into T-54,
 * then hands the other pipeline records to {@link BusinessStageRecordCopier} (T-45 rule 16).
 */
@Component
@Profile("migration")
@RequiredArgsConstructor
class BusinessStageCopier {

    private final JdbcTemplate jdbc;
    private final MigrationJdbcSupport support;
    private final BusinessStageRecordCopier recordCopier;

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
            Integer tenure = resolveTenure(sched, app);
            RateTerms terms = resolveRateTerms(sched, app, rate, tenure);
            if (terms == null) {
                support.recordDiff(runId, "BUSINESS", "APP_PREREQ_MISSING", legacyKey,
                    "interest_basis", "MISSING", "SKIPPED", "MISSING_RATE_BASIS");
                return null;
            }
            rate = terms.rate();
            RateBasis rateBasis = terms.basis();
            if (terms.legacyRate() != null) {
                support.recordResolvedDiff(runId, "BUSINESS", "RATE_BASIS_DERIVED", legacyKey,
                    "interest_rate", terms.legacyRate().toPlainString() + " FLAT",
                    rate.toPlainString() + " " + rateBasis.name(), "LEGACY_ONE_TIME_INTEREST");
            }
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
        recordCopier.copyTeleVerifications(runId, legacyAppId, legacyKey, targetAppId, targetCustomerId, guarantorIds, appliedOn);
        recordCopier.copyShopVerifications(runId, legacyAppId, legacyKey, targetAppId, appliedOn);
        recordCopier.copyProcessingFee(runId, legacyAppId, legacyKey, targetAppId, appliedOn, cols);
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

    /** Rule 16: the one stage row that is invented, for an application that passed the document stage. */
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

    StageColumns probeStageColumns() {
        return new StageColumns(
            support.columnExists("sn_legacy", "processing_fee_records", "payment_method"),
            support.columnExists("sn_legacy", "processing_fee_records", "paid_date")
        );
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

    /** Rate and basis stored on the new rows; {@code legacyRate} is set only when derived from one-time interest. */
    record RateTerms(BigDecimal rate, RateBasis basis, BigDecimal legacyRate) {
    }

    /**
     * Rule 9: the basis comes from legacy, or from the stored one-time interest when a basis reproduces it exactly
     * ({@link LegacyFlatInterest}); otherwise the loan is listed. Nothing is assumed.
     */
    static RateTerms resolveRateTerms(Map<String, Object> sched, Map<String, Object> app, BigDecimal rate, Integer tenure) {
        if (rate == null) {
            return null;
        }
        RateBasis stored = resolveRateBasis(sched, app);
        if (stored != null) {
            return new RateTerms(rate, stored, null);
        }
        if (sched == null) {
            return null;
        }
        LegacyFlatInterest.Terms derived = LegacyFlatInterest.resolve(
            asNullableBigDecimal(sched.get("disbursed_amount")), rate, tenure,
            asNullableBigDecimal(sched.get("interest_amount")));
        return derived == null ? null : new RateTerms(derived.rate(), derived.basis(), derived.legacyRate());
    }

    /** The basis as legacy stored it, or null when absent or unknown. */
    static RateBasis resolveRateBasis(Map<String, Object> sched, Map<String, Object> app) {
        String raw = sched != null ? asString(sched.get("interest_basis")) : null;
        if (raw == null || raw.isBlank()) {
            raw = asString(app.get("interest_basis"));
        }
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String upper = raw.trim().toUpperCase(Locale.ROOT);
        if ("ANNUAL".equals(upper)) {
            return RateBasis.ANNUAL;
        }
        if ("MONTHLY".equals(upper)) {
            return RateBasis.MONTHLY;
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
