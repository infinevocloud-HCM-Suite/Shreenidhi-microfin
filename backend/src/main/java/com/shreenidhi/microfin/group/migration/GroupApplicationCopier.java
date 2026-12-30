package com.shreenidhi.microfin.group.migration;

import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.asNullableBigDecimal;
import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.asNullableRate;
import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.asString;
import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.firstDate;
import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.toLocalDate;
import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.toNullableInt;
import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.trimMax;
import static com.shreenidhi.microfin.group.migration.GroupStageRecordCopier.pickFirst;

import com.shreenidhi.microfin.common.migration.MigrationJdbcSupport;
import com.shreenidhi.microfin.common.migration.MigrationSkipException;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.core.products.ProductCatalog.ProductTerms;
import com.shreenidhi.microfin.group.migration.GroupStageRecordCopier.GroupLoanColumns;
import com.shreenidhi.microfin.ledger.domain.RateBasis;
import com.shreenidhi.microfin.ledger.schedule.LegacyFlatInterest;
import com.shreenidhi.microfin.ledger.domain.RepaymentFrequency;
import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Copies legacy group loan applications ({@code member_loans}) into {@code sn_group.member_loan_application}
 * and delegates tele-verification and processing-fee rows to {@link GroupStageRecordCopier} (T-14 rules 10–12).
 */
@Component
@Profile("migration")
@RequiredArgsConstructor
class GroupApplicationCopier {


    private final JdbcTemplate jdbc;
    private final MigrationJdbcSupport support;
    private final GroupStageRecordCopier recordCopier;

    Long upsertApplicationAndStages(
        Long runId,
        long legacyId,
        String legacyKey,
        String loanCode,
        Map<String, Object> ml,
        String upperStatus,
        boolean isDisbursed,
        Long targetMemberId,
        Long targetCentreId,
        Long targetBranchId,
        Long productId,
        ProductTerms productTerms,
        int fallbackTenure,
        Set<String> validGroupStages,
        GroupLoanColumns cols,
        List<Map<String, Object>> disbRows,
        Map<Long, Long> userMapByLegacyId,
        Map<String, Long> userMapByCode
    ) {
        String migStr = String.valueOf(legacyId);
        List<Long> existingIds = jdbc.queryForList(
            "SELECT id FROM sn_group.member_loan_application WHERE migrated_from = ? LIMIT 1",
            Long.class, migStr);
        Long targetAppId;
        LocalDate appliedOn;
        if (!existingIds.isEmpty()) {
            targetAppId = existingIds.get(0);
            appliedOn = toLocalDate(jdbc.queryForObject(
                "SELECT applied_on FROM sn_group.member_loan_application WHERE id = ?", Date.class, targetAppId));
        } else {
            BigDecimal requested = asNullableBigDecimal(ml.get("loan_amount"));
            if (requested == null || requested.compareTo(BigDecimal.ZERO) <= 0) {
                throw new MigrationSkipException("LOAN_PREREQ_MISSING", "loan_amount", "MISSING_OR_ZERO", "MISSING_AMOUNT");
            }
            appliedOn = resolveAppliedDate(ml, disbRows);
            if (appliedOn == null) {
                throw new MigrationSkipException("APP_PREREQ_MISSING", "applied_on", "MISSING", "MISSING_DATE");
            }
            BigDecimal rate = asNullableRate(ml.get("interest_rate"));
            Integer tenure = toNullableInt(ml.get("tenure_months"));
            RepaymentFrequency frequency = resolveFrequency(asString(ml.get("emi_frequency")));
            String rawBasis = asString(ml.get("interest_basis"));
            BigDecimal storedInterest = asNullableBigDecimal(ml.get("interest_amount"));
            RateBasis rateBasis;

            if (isDisbursed) {
                if (rate == null || rate.compareTo(BigDecimal.ZERO) <= 0) {
                    throw new MigrationSkipException("LOAN_PREREQ_MISSING", "interest_rate", "MISSING", "MISSING_RATE");
                }
                if (tenure == null || tenure < 1) {
                    throw new MigrationSkipException("LOAN_PREREQ_MISSING", "tenure_months", "MISSING", "MISSING_TENURE");
                }
                if (frequency == null) {
                    throw new MigrationSkipException("LOAN_PREREQ_MISSING", "emi_frequency", "MISSING", "MISSING_FREQUENCY");
                }
                RateTerms terms = resolveRateTerms(requested, rate, tenure, rawBasis, storedInterest);
                rate = terms.rate();
                rateBasis = terms.basis();
                if (terms.legacyRate() != null) {
                    support.recordResolvedDiff(runId, "GROUP", "RATE_BASIS_DERIVED", legacyKey,
                        "interest_rate", terms.legacyRate().toPlainString() + " FLAT",
                        rate.toPlainString() + " " + rateBasis.name(), "LEGACY_ONE_TIME_INTEREST");
                }
            } else {
                // Rule 10: every APPLIED / REJECTED row becomes an application; fall back missing terms to GL-STD.
                boolean defaulted = false;
                if (rate == null || rate.compareTo(BigDecimal.ZERO) <= 0) {
                    rate = productTerms.interestRate();
                    defaulted = true;
                }
                if (tenure == null || tenure < 1) {
                    tenure = Math.max(1, fallbackTenure);
                    defaulted = true;
                }
                if (frequency == null) {
                    frequency = defaultFrequency(productTerms);
                    defaulted = true;
                }
                RateTerms parsed = tryParseNonDisbursedTerms(requested, rate, tenure, rawBasis, storedInterest);
                rateBasis = parsed == null ? null : parsed.basis();
                if (parsed != null) {
                    rate = parsed.rate();
                }
                if (rateBasis == null) {
                    rateBasis = RateBasis.valueOf(productTerms.rateBasis().name());
                    defaulted = true;
                }
                if (defaulted) {
                    support.recordDiff(runId, "GROUP", "APP_TERMS_DEFAULTED", legacyKey,
                        "terms", "MISSING_NON_DISBURSED", "GL_STD_DEFAULT", "TERMS_DEFAULTED");
                }
            }

            BigDecimal sanctioned = isDisbursed ? requested : null;
            String appStatus = resolveAppStatus(upperStatus);
            String stageCode = resolveGroupStage(
                runId, legacyKey, asString(ml.get("stage_col")), isDisbursed, validGroupStages);
            String stageStatus = resolveStageStatus(upperStatus, isDisbursed);
            String appNumber = trimMax(loanCode, 30);

            jdbc.update(
                "INSERT INTO sn_group.member_loan_application "
                    + "(application_number, member_id, centre_id, branch_id, product_id, requested_amount, "
                    + "sanctioned_amount, interest_rate, rate_basis, interest_method, repayment_frequency, "
                    + "tenure_months, loan_purpose, current_stage, stage_status, status, rejection_reason, "
                    + "applied_on, migrated_from, created_at, created_by) "
                    + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'FLAT', ?, ?, ?, ?, ?, ?, ?, ?, ?, NOW(3), ?)",
                appNumber, targetMemberId, targetCentreId, targetBranchId, productId, requested, sanctioned,
                rate, rateBasis.name(), frequency.name(), tenure,
                trimMax(asString(ml.get("loan_purpose")), 200),
                stageCode, stageStatus, appStatus,
                trimMax(asString(ml.get("rejection_reason")), 500),
                Date.valueOf(appliedOn), migStr, SystemUser.ID
            );
            targetAppId = jdbc.queryForObject(
                "SELECT id FROM sn_group.member_loan_application WHERE migrated_from = ?", Long.class, migStr);
            support.upsertIdMap("GROUP_APP", legacyId, appNumber, "sn_group", "member_loan_application", targetAppId);
        }

        recordCopier.copyTeleVerifications(
            runId, legacyKey, loanCode, targetAppId, targetMemberId, appliedOn, cols, userMapByLegacyId, userMapByCode);
        recordCopier.copyProcessingFee(
            runId, legacyKey, loanCode, targetAppId, ml, appliedOn, cols, userMapByLegacyId, userMapByCode);
        return targetAppId;
    }

    /** Rate and basis stored on the new rows; {@code legacyRate} is set only when derived from one-time interest. */
    record RateTerms(BigDecimal rate, RateBasis basis, BigDecimal legacyRate) {
    }

    /**
     * Rule 16: a stored basis is used as is. A null basis (legacy one-time interest) is accepted only as the ANNUAL
     * or MONTHLY terms that reproduce the stored interest exactly ({@link LegacyFlatInterest}); otherwise the loan
     * is skipped and listed.
     */
    static RateTerms resolveRateTerms(
        BigDecimal principal,
        BigDecimal rate,
        int tenureMonths,
        String rawBasis,
        BigDecimal storedInterest
    ) {
        if (rawBasis != null && !rawBasis.isBlank()) {
            String upper = rawBasis.trim().toUpperCase(Locale.ROOT);
            if ("ANNUAL".equals(upper)) {
                return new RateTerms(rate, RateBasis.ANNUAL, null);
            }
            if ("MONTHLY".equals(upper)) {
                return new RateTerms(rate, RateBasis.MONTHLY, null);
            }
            throw new MigrationSkipException("LOAN_PREREQ_MISSING", "interest_basis", "INVALID", "INVALID_RATE_BASIS");
        }
        LegacyFlatInterest.Terms derived = LegacyFlatInterest.resolve(principal, rate, tenureMonths, storedInterest);
        if (derived != null) {
            return new RateTerms(derived.rate(), derived.basis(), derived.legacyRate());
        }
        throw new MigrationSkipException("LOAN_PREREQ_MISSING", "interest_basis", "ONE_TIME_MISMATCH", "INVALID_ONE_TIME_INTEREST");
    }

    static RepaymentFrequency resolveFrequency(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return switch (raw.trim().toUpperCase(Locale.ROOT)) {
            case "DAILY" -> RepaymentFrequency.DAILY;
            case "WEEKLY" -> RepaymentFrequency.WEEKLY;
            case "FORTNIGHTLY" -> RepaymentFrequency.FORTNIGHTLY;
            case "MONTHLY" -> RepaymentFrequency.MONTHLY;
            default -> null;
        };
    }

    private static RateTerms tryParseNonDisbursedTerms(
        BigDecimal principal,
        BigDecimal rate,
        int tenureMonths,
        String rawBasis,
        BigDecimal storedInterest
    ) {
        if (rawBasis != null && !rawBasis.isBlank()) {
            String upper = rawBasis.trim().toUpperCase(Locale.ROOT);
            if ("ANNUAL".equals(upper)) {
                return new RateTerms(rate, RateBasis.ANNUAL, null);
            }
            if ("MONTHLY".equals(upper)) {
                return new RateTerms(rate, RateBasis.MONTHLY, null);
            }
            return null;
        }
        LegacyFlatInterest.Terms derived = LegacyFlatInterest.resolve(principal, rate, tenureMonths, storedInterest);
        return derived == null ? null : new RateTerms(derived.rate(), derived.basis(), derived.legacyRate());
    }

    private static RepaymentFrequency defaultFrequency(ProductTerms terms) {
        if (terms.allowedFrequencies() == null || terms.allowedFrequencies().isEmpty()) {
            return RepaymentFrequency.MONTHLY;
        }
        if (terms.allowedFrequencies().contains(com.shreenidhi.microfin.core.products.api.RepaymentFrequency.WEEKLY)) {
            return RepaymentFrequency.WEEKLY;
        }
        if (terms.allowedFrequencies().contains(com.shreenidhi.microfin.core.products.api.RepaymentFrequency.MONTHLY)) {
            return RepaymentFrequency.MONTHLY;
        }
        return RepaymentFrequency.valueOf(terms.allowedFrequencies().iterator().next().name());
    }

    private String resolveGroupStage(
        Long runId,
        String legacyKey,
        String rawStage,
        boolean isDisbursed,
        Set<String> validGroupStages
    ) {
        if (rawStage == null || rawStage.isBlank()) {
            support.recordDiff(runId, "GROUP", "APP_STAGE_NOT_SET", legacyKey,
                "current_stage", "MISSING", "NULL", "STAGE_NOT_SET");
            return null;
        }
        String u = rawStage.trim().toUpperCase(Locale.ROOT);
        String mapped = switch (u) {
            case "APPLY" -> "APPLY";
            case "DOC_PENDING", "DOC_VERIFIED", "DOCUMENTS" -> "DOCUMENTS";
            case "TELE_PENDING", "TELE_VERIFIED", "TELE_VERIFICATION" -> "TELE_VERIFICATION";
            case "FEE_PAID", "FEE" -> "FEE";
            case "DISBURSED", "DISBURSEMENT" -> "DISBURSEMENT";
            default -> u;
        };
        if (validGroupStages.contains(mapped)) {
            return mapped;
        }
        support.recordDiff(runId, "GROUP", "APP_STAGE_NOT_SET", legacyKey,
            "current_stage", "UNKNOWN", "NULL", "STAGE_NOT_SET");
        return null;
    }

    private static String resolveAppStatus(String upperStatus) {
        if ("APPLIED".equals(upperStatus)) {
            return "IN_PROGRESS";
        }
        if ("REJECTED".equals(upperStatus)) {
            return "REJECTED";
        }
        return "DISBURSED";
    }

    private static String resolveStageStatus(String upperStatus, boolean isDisbursed) {
        if (isDisbursed) {
            return "DONE";
        }
        return "REJECTED".equals(upperStatus) ? "FAILED" : "PENDING";
    }

    private static LocalDate resolveAppliedDate(Map<String, Object> ml, List<Map<String, Object>> disbRows) {
        Object disbDt = null;
        if (!disbRows.isEmpty()) {
            disbDt = disbRows.get(0).get("disbursed_date") != null
                ? disbRows.get(0).get("disbursed_date")
                : disbRows.get(0).get("disbursement_date");
        }
        return firstDate(ml.get("applied_dt"), ml.get("created_dt"), disbDt);
    }

    String buildMemberLoansSelect(GroupLoanColumns c) {
        List<String> cols = c.loanColumns();
        String statusCol = pickFirst(cols, "status", "loan_status");
        String stageCol = pickFirst(cols, "stage", "current_stage");
        String appliedCol = pickFirst(cols, "applied_date", "applied_on", "application_date");
        String createdCol = pickFirst(cols, "created_at", "applied_date", "applied_on");
        String rejCol = pickFirst(cols, "rejection_reason");
        String purpCol = pickFirst(cols, "loan_purpose", "purpose");
        String miscCol = pickFirst(cols, "miscellenous_fee", "miscellaneous_fee");

        return "SELECT id, member_loan_id, member_id, center_id, loan_amount, interest_rate, "
            + "interest_basis, tenure_months, interest_amount, total_payable_amount, emi_frequency"
            + (statusCol != null ? ", " + statusCol + " AS status_col" : ", NULL AS status_col")
            + (stageCol != null ? ", " + stageCol + " AS stage_col" : ", NULL AS stage_col")
            + (appliedCol != null ? ", " + appliedCol + " AS applied_dt" : ", NULL AS applied_dt")
            + (createdCol != null ? ", " + createdCol + " AS created_dt" : ", NULL AS created_dt")
            + (rejCol != null ? ", " + rejCol + " AS rejection_reason" : ", NULL AS rejection_reason")
            + (purpCol != null ? ", " + purpCol + " AS loan_purpose" : ", NULL AS loan_purpose")
            + (miscCol != null ? ", " + miscCol + " AS miscellenous_fee" : ", NULL AS miscellenous_fee")
            + " FROM sn_legacy.member_loans ORDER BY id";
    }

    GroupLoanColumns probeColumns() {
        List<String> loanCols = listColumns("member_loans");
        boolean teleExists = support.tableExists("sn_legacy", "loan_televerification");
        List<String> teleCols = teleExists ? listColumns("loan_televerification") : List.of();
        boolean feeExists = support.tableExists("sn_legacy", "loan_processing_fee");
        List<String> feeCols = feeExists ? listColumns("loan_processing_fee") : List.of();
        return new GroupLoanColumns(loanCols, teleExists, teleCols, feeExists, feeCols);
    }

    private List<String> listColumns(String table) {
        return jdbc.queryForList(
            "SELECT LOWER(column_name) FROM information_schema.columns "
                + "WHERE table_schema = 'sn_legacy' AND table_name = ?",
            String.class, table);
    }
}
