package com.shreenidhi.microfin.business.migration;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.money.Money;
import com.shreenidhi.microfin.common.security.JobActor;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.products.ProductCatalog;
import com.shreenidhi.microfin.core.products.ProductCatalog.ProductTerms;
import com.shreenidhi.microfin.ledger.domain.ChargeType;
import com.shreenidhi.microfin.ledger.domain.InterestMethod;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.domain.PaymentMode;
import com.shreenidhi.microfin.ledger.domain.RateBasis;
import com.shreenidhi.microfin.ledger.domain.RepaymentFrequency;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccount;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccountRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanCharge;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanChargeRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanStatusHistory;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanStatusHistoryRepository;
import com.shreenidhi.microfin.ledger.journal.JournalService;
import com.shreenidhi.microfin.ledger.posting.MigrationReceiptCommand;
import com.shreenidhi.microfin.ledger.posting.PostingService;
import com.shreenidhi.microfin.ledger.posting.api.DuesResponse;
import com.shreenidhi.microfin.ledger.schedule.ScheduleRequest;
import com.shreenidhi.microfin.ledger.schedule.ScheduleResult;
import com.shreenidhi.microfin.ledger.schedule.ScheduleService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * T-13 offline business-loan migration service: copies business stage records, rebuilds
 * daily schedules via {@link ScheduleService}, re-posts historical receipts through
 * {@link PostingService#replay}, and logs non-PII conflicts in {@code sn_legacy.migration_diff}.
 */
@Slf4j
@Service
@Profile("migration")
@RequiredArgsConstructor
public class BusinessLoanMigrationService {

    private static final String MODE_FULL = "FULL";
    private static final String STEP_NAME = "04-loans-replay";

    private final JdbcTemplate jdbc;
    private final PlatformTransactionManager txManager;
    private final ProductCatalog productCatalog;
    private final ScheduleService scheduleService;
    private final JournalService journalService;
    private final PostingService postingService;
    private final BusinessLoanAccountRepository loanAccounts;
    private final BusinessLoanChargeRepository loanCharges;
    private final BusinessLoanStatusHistoryRepository statusHistory;
    private final Clock clock;

    @PersistenceContext
    private EntityManager entityManager;

    /** Runs full idempotent migration of legacy business applications, loans, charges, and receipts. */
    public Map<String, Object> migrateBusinessLoans() {
        Long runId = startRun();
        JobActor.set(SystemUser.ID);
        try {
            Map<String, Object> counts = executeMigration(runId);
            finishRun(runId, "SUCCESS", toJson(counts), null);
            log.info("T-13 business loan migration finished: {}", counts);
            return counts;
        } catch (RuntimeException ex) {
            finishRun(runId, "FAILED", null, ex.getMessage());
            throw ex;
        } finally {
            JobActor.clear();
        }
    }

    private Map<String, Object> executeMigration(Long runId) {
        Long productId = findBlProductId();
        ProductTerms productTerms = productCatalog.termsOf(productId);
        LocalDate penaltyStartDefault = loadLegacyPenaltyStartDate();

        Map<Long, Long> branchMap = loadIdMap("BRANCH");
        Map<Long, String> branchCodeByTargetId = loadBranchCodes();
        Map<Long, Long> customerMap = loadIdMap("CUSTOMER");
        Map<Long, Long> userMapByLegacyId = loadIdMap("USER");
        Map<String, Long> userMapByCode = loadUserCodeMap();

        Set<String> alreadyMigratedLoanApps = new HashSet<>(jdbc.queryForList(
            "SELECT migrated_from FROM sn_business.loan_account WHERE migrated_from IS NOT NULL",
            String.class
        ));
        Set<String> usedNonCashRefs = new HashSet<>(jdbc.queryForList(
            "SELECT CONCAT(mode, '|', reference) FROM sn_business.loan_receipt WHERE reference IS NOT NULL",
            String.class
        ));

        List<Map<String, Object>> legacyApps = jdbc.queryForList(
            "SELECT id, branch_id, customer_id, loan_amount, existing_loan_amount, loan_purpose, "
                + "business_address, current_stage, stage_status, submission_date, rejection_reason, "
                + "interest_basis, interest_rate, tenure_months, rate_set_by, created_by_user_id "
                + "FROM sn_legacy.loan_applications ORDER BY id"
        );

        Map<Long, Map<String, Object>> scheduleByApp = indexByAppId(
            "SELECT id, loan_application_id, disbursed_amount, disbursed_date, interest_amount, "
                + "total_amount, interest_basis, interest_rate_input, interest_rate, tenure, status, "
                + "loan_start_date, loan_end_date "
                + "FROM sn_legacy.loan_schedule ORDER BY id"
        );
        Map<Long, Map<String, Object>> disbursementByApp = indexByAppId(
            "SELECT id, loan_application_id, agent_id, disbursed_amount, disbursement_date, "
                + "payment_method, transaction_reference, collection_agent_user_id "
                + "FROM sn_legacy.disbursement_records ORDER BY id"
        );

        int appsCopied = 0;
        int loansMigrated = 0;
        int loansSkippedExisting = 0;
        int loansQuarantined = 0;
        int schedulesWritten = 0;
        int chargesInserted = 0;
        int receiptsReplayed = 0;
        int loansClosed = 0;
        int stageRecordsCopied = 0;

        TransactionTemplate perLoanTx = new TransactionTemplate(txManager);
        perLoanTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

        int appsProcessed = 0;
        for (Map<String, Object> app : legacyApps) {
            appsProcessed++;
            if (appsProcessed % 25 == 0) {
                log.info("T-13 progress: {}/{} applications (loansMigrated={}, quarantined={})",
                    appsProcessed, legacyApps.size(), loansMigrated, loansQuarantined);
            }
            long legacyAppId = toLong(app.get("id"));
            String legacyKey = "APP-" + legacyAppId;

            Long targetBranchId = branchMap.get(toLong(app.get("branch_id")));
            Long targetCustomerId = customerMap.get(toLong(app.get("customer_id")));
            if (targetBranchId == null || targetCustomerId == null) {
                recordDiff(
                    runId, "BUSINESS", "LOAN_PREREQ_MISSING", legacyKey,
                    targetCustomerId == null ? "customer_id" : "branch_id",
                    "MISSING", "SKIPPED", "MISSING_PREREQ"
                );
                loansQuarantined++;
                continue;
            }

            Map<String, Object> sched = scheduleByApp.get(legacyAppId);
            Map<String, Object> disb = disbursementByApp.get(legacyAppId);
            boolean isDisbursed = sched != null || disb != null;

            String branchCode = branchCodeByTargetId.getOrDefault(targetBranchId, "B000");
            Long targetAppId = perLoanTx.execute(status -> upsertApplicationAndStages(
                runId, legacyAppId, legacyKey, app, sched, isDisbursed,
                targetCustomerId, targetBranchId, branchCode, productId, productTerms
            ));
            appsCopied++;
            stageRecordsCopied++;

            if (!isDisbursed || targetAppId == null) {
                continue;
            }

            String migStr = String.valueOf(legacyAppId);
            if (alreadyMigratedLoanApps.contains(migStr)) {
                loansSkippedExisting++;
                continue;
            }

            try {
                LoanMigrationOutcome outcome = perLoanTx.execute(status -> migrateDisbursedLoan(
                    legacyAppId, targetAppId, targetCustomerId, targetBranchId, branchCode,
                    productId, productTerms, penaltyStartDefault, app, sched, disb,
                    userMapByLegacyId, userMapByCode, usedNonCashRefs
                ));
                if (outcome != null) {
                    loansMigrated++;
                    schedulesWritten += outcome.installments();
                    chargesInserted += outcome.charges();
                    receiptsReplayed += outcome.receipts();
                    if (outcome.closed()) {
                        loansClosed++;
                    }
                    alreadyMigratedLoanApps.add(migStr);
                }
            } catch (RuntimeException ex) {
                String code = extractErrorCode(ex);
                recordDiff(runId, "BUSINESS", "LOAN_REPLAY_CONFLICT", legacyKey, code, "INVALID", "QUARANTINED", code);
                loansQuarantined++;
                log.warn("T-13 quarantined {} reason={} detail={}", legacyKey, code, ex.getMessage(), ex);
            }
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("applicationsProcessed", legacyApps.size());
        result.put("appsCopied", appsCopied);
        result.put("stageRecordsCopied", stageRecordsCopied);
        result.put("loansMigrated", loansMigrated);
        result.put("loansSkippedExisting", loansSkippedExisting);
        result.put("loansQuarantined", loansQuarantined);
        result.put("installmentsGenerated", schedulesWritten);
        result.put("chargesInserted", chargesInserted);
        result.put("receiptsReplayed", receiptsReplayed);
        result.put("loansClosed", loansClosed);
        return result;
    }

    private Long upsertApplicationAndStages(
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
        ProductTerms productTerms
    ) {
        String migStr = String.valueOf(legacyAppId);
        List<Long> existingIds = jdbc.queryForList(
            "SELECT id FROM sn_business.loan_application WHERE migrated_from = ? LIMIT 1",
            Long.class,
            migStr
        );

        String appNumber = trimMax("APP-" + branchCode + "-" + String.format("%06d", legacyAppId), 30);
        BigDecimal requested = scaleMoney(asBigDecimal(app.get("loan_amount")), productTerms.minAmount());
        BigDecimal sanctioned = isDisbursed ? requested : null;
        BigDecimal rate = resolveRate(sched, app, productTerms);
        RateBasis rateBasis = resolveRateBasis(sched, app, productTerms);
        int tenure = resolveTenure(sched, app);
        String currentStage = normalizeStageCode(asString(app.get("current_stage")), isDisbursed);
        String stageStatus = normalizeStageStatus(asString(app.get("stage_status")), isDisbursed);
        String appStatus = resolveApplicationStatus(asString(app.get("current_stage")), asString(app.get("stage_status")), isDisbursed);
        LocalDate appliedOn = toLocalDate(app.get("submission_date"));
        if (appliedOn == null) {
            appliedOn = AppTime.today(clock);
        }

        Long targetAppId;
        if (existingIds.isEmpty()) {
            jdbc.update(
                "INSERT INTO sn_business.loan_application "
                    + "(application_number, customer_id, branch_id, product_id, requested_amount, sanctioned_amount, "
                    + "interest_rate, rate_basis, tenure_months, loan_purpose, existing_loan_amount, shop_address, "
                    + "current_stage, stage_status, status, rejection_reason, applied_on, migrated_from, created_at, created_by) "
                    + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NOW(3), 1)",
                appNumber, targetCustomerId, targetBranchId, productId, requested, sanctioned,
                rate, rateBasis.name(), tenure, trimMax(asString(app.get("loan_purpose")), 255),
                asNullableBigDecimal(app.get("existing_loan_amount")),
                trimMax(asString(app.get("business_address")), 500),
                currentStage, stageStatus, appStatus, trimMax(asString(app.get("rejection_reason")), 500),
                Date.valueOf(appliedOn), migStr
            );
            targetAppId = jdbc.queryForObject(
                "SELECT id FROM sn_business.loan_application WHERE migrated_from = ?",
                Long.class,
                migStr
            );
        } else {
            targetAppId = existingIds.get(0);
        }

        upsertIdMap("BUSINESS_APP", legacyAppId, appNumber, "sn_business", "loan_application", targetAppId);
        copyGuarantors(runId, legacyAppId, legacyKey, targetAppId);
        copyStageVerificationsAndFee(legacyAppId, targetAppId, currentStage, appliedOn, isDisbursed);
        return targetAppId;
    }

    private void copyGuarantors(Long runId, long legacyAppId, String legacyKey, Long targetAppId) {
        Integer existing = jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_business.guarantor WHERE application_id = ?",
            Integer.class,
            targetAppId
        );
        if (existing != null && existing > 0) {
            return;
        }
        List<Map<String, Object>> rows = jdbc.queryForList(
            "SELECT id, aadhar, business, name, phone, relation FROM sn_legacy.guarantors "
                + "WHERE loan_application_id = ? ORDER BY id",
            legacyAppId
        );
        int seq = 0;
        for (Map<String, Object> g : rows) {
            String name = trimMax(asString(g.get("name")), 120);
            String phone = normalizePhone(asString(g.get("phone")));
            String aadhaar = normalizeAadhaar(asString(g.get("aadhar")));
            if (name == null || phone == null || aadhaar == null) {
                recordDiff(runId, "BUSINESS", "GUARANTOR_HYGIENE", legacyKey, "guarantor:" + g.get("id"), "INVALID", "SKIPPED", "INVALID_GUARANTOR_DATA");
                continue;
            }
            seq++;
            jdbc.update(
                "INSERT INTO sn_business.guarantor "
                    + "(application_id, seq_no, name, phone, aadhaar_number, relation, occupation, created_at, created_by) "
                    + "VALUES (?, ?, ?, ?, ?, ?, ?, NOW(3), 1)",
                targetAppId, seq, name, phone, aadhaar,
                trimMax(asString(g.get("relation")), 40),
                trimMax(asString(g.get("business")), 80)
            );
        }
    }

    private void copyStageVerificationsAndFee(
        long legacyAppId,
        Long targetAppId,
        String currentStage,
        LocalDate appliedOn,
        boolean isDisbursed
    ) {
        // Document verification placeholder if progressed past DOCUMENTS
        if (isDisbursed || !"APPLY".equals(currentStage)) {
            Integer docCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM sn_business.document_verification WHERE application_id = ?",
                Integer.class,
                targetAppId
            );
            if (docCount != null && docCount == 0) {
                jdbc.update(
                    "INSERT INTO sn_business.document_verification (application_id, result, remarks, verified_on, created_at, created_by) "
                        + "VALUES (?, 'APPROVED', 'Migrated document stage', ?, NOW(3), 1)",
                    targetAppId, Date.valueOf(appliedOn)
                );
            }
        }

        Integer tvCount = jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_business.tele_verification WHERE application_id = ?",
            Integer.class,
            targetAppId
        );
        if (tvCount != null && tvCount == 0) {
            List<Map<String, Object>> tvRows = jdbc.queryForList(
                "SELECT applicant_overall_status, applicant_overall_remarks, "
                    + "guarantor1_overall_status, guarantor1_overall_remarks, "
                    + "guarantor2_overall_status, guarantor2_overall_remarks, verification_date "
                    + "FROM sn_legacy.televerification_records WHERE loan_application_id = ? ORDER BY id",
                legacyAppId
            );
            int attempt = 0;
            for (Map<String, Object> tv : tvRows) {
                attempt++;
                LocalDate callDate = Optional.ofNullable(toLocalDate(tv.get("verification_date"))).orElse(appliedOn);
                insertTeleRow(targetAppId, "APPLICANT", attempt, callDate,
                    asString(tv.get("applicant_overall_status")), asString(tv.get("applicant_overall_remarks")));
                if (tv.get("guarantor1_overall_status") != null) {
                    insertTeleRow(targetAppId, "GUARANTOR_1", attempt, callDate,
                        asString(tv.get("guarantor1_overall_status")), asString(tv.get("guarantor1_overall_remarks")));
                }
                if (tv.get("guarantor2_overall_status") != null) {
                    insertTeleRow(targetAppId, "GUARANTOR_2", attempt, callDate,
                        asString(tv.get("guarantor2_overall_status")), asString(tv.get("guarantor2_overall_remarks")));
                }
            }
        }

        Integer svCount = jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_business.shop_verification WHERE application_id = ?",
            Integer.class,
            targetAppId
        );
        if (svCount != null && svCount == 0) {
            List<Map<String, Object>> svRows = jdbc.queryForList(
                "SELECT shop_address_verified, business_activity_verified, shop_existence_verified, "
                    + "overall_status, remarks, verification_date "
                    + "FROM sn_legacy.shop_verification_records WHERE loan_application_id = ? ORDER BY id DESC LIMIT 1",
                legacyAppId
            );
            if (!svRows.isEmpty()) {
                Map<String, Object> sv = svRows.get(0);
                LocalDate visitDate = Optional.ofNullable(toLocalDate(sv.get("verification_date"))).orElse(appliedOn);
                String result = "REJECTED".equalsIgnoreCase(asString(sv.get("overall_status"))) ? "REJECTED" : "APPROVED";
                String remarks = Optional.ofNullable(trimMax(asString(sv.get("remarks")), 500)).orElse("Migrated shop visit");
                jdbc.update(
                    "INSERT INTO sn_business.shop_verification "
                        + "(application_id, visit_date, address_verified, activity_verified, existence_verified, result, remarks, created_at, created_by) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, NOW(3), 1)",
                    targetAppId, Date.valueOf(visitDate),
                    toBit(sv.get("shop_address_verified")),
                    toBit(sv.get("business_activity_verified")),
                    toBit(sv.get("shop_existence_verified")),
                    result, remarks
                );
            }
        }

        Integer feeCount = jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_business.processing_fee WHERE application_id = ?",
            Integer.class,
            targetAppId
        );
        if (feeCount != null && feeCount == 0) {
            List<Map<String, Object>> feeRows = jdbc.queryForList(
                "SELECT fee_percent, calculated_fee, amount_paid FROM sn_legacy.processing_fee_records "
                    + "WHERE loan_application_id = ? ORDER BY id DESC LIMIT 1",
                legacyAppId
            );
            if (!feeRows.isEmpty()) {
                Map<String, Object> fee = feeRows.get(0);
                BigDecimal feePct = Optional.ofNullable(asNullableBigDecimal(fee.get("fee_percent"))).orElse(BigDecimal.ZERO);
                BigDecimal feeAmt = scaleMoney(asNullableBigDecimal(fee.get("calculated_fee")),
                    scaleMoney(asNullableBigDecimal(fee.get("amount_paid")), BigDecimal.ZERO));
                jdbc.update(
                    "INSERT INTO sn_business.processing_fee "
                        + "(application_id, fee_percent, fee_amount, gst_amount, status, created_at, created_by) "
                        + "VALUES (?, ?, ?, 0.00, 'PAID', NOW(3), 1)",
                    targetAppId, feePct, feeAmt
                );
            }
        }
    }

    private LoanMigrationOutcome migrateDisbursedLoan(
        long legacyAppId,
        Long targetAppId,
        Long targetCustomerId,
        Long targetBranchId,
        String branchCode,
        Long productId,
        ProductTerms productTerms,
        LocalDate penaltyStartDefault,
        Map<String, Object> app,
        Map<String, Object> sched,
        Map<String, Object> disb,
        Map<Long, Long> userMapByLegacyId,
        Map<String, Long> userMapByCode,
        Set<String> usedNonCashRefs
    ) {
            BigDecimal principal = scaleMoney(
                disb != null ? asNullableBigDecimal(disb.get("disbursed_amount")) : null,
                scaleMoney(sched != null ? asNullableBigDecimal(sched.get("disbursed_amount")) : null,
                    scaleMoney(asNullableBigDecimal(app.get("loan_amount")), productTerms.minAmount()))
            );
            BigDecimal rate = resolveRate(sched, app, productTerms);
            RateBasis rateBasis = resolveRateBasis(sched, app, productTerms);
            int tenure = resolveTenure(sched, app);
            LocalDate disbursedOn = Optional.ofNullable(
                toLocalDate(disb != null ? disb.get("disbursement_date") : (sched != null ? sched.get("disbursed_date") : null))
            ).orElse(toLocalDate(app.get("submission_date")));
            if (disbursedOn == null) {
                disbursedOn = AppTime.today(clock);
            }

            String loanNumber = trimMax("BL-" + branchCode + "-" + String.format("%06d", legacyAppId), 30);

            BusinessLoanAccount account = new BusinessLoanAccount();
            account.setApplicationId(targetAppId);
            account.setLoanNumber(loanNumber);
            account.setBorrowerId(targetCustomerId);
            account.setBranchId(targetBranchId);
            account.setProductId(productId);
            account.setPrincipal(principal);
            account.setInterestRate(rate);
            account.setRateBasis(rateBasis);
            account.setInterestMethod(InterestMethod.FLAT);
            account.setTenureMonths(tenure);
            account.setRepaymentFrequency(RepaymentFrequency.DAILY);
            account.setDisbursedOn(disbursedOn);
            account.setStartDate(disbursedOn.plusDays(1));
            account.setEndDate(disbursedOn.plusMonths(tenure));
            account.setPenaltyStartDate(penaltyStartDefault != null ? penaltyStartDefault : disbursedOn);
            account.setStatus(LoanStatus.ACTIVE);
            account.setStatusChangedAt(AppTime.now(clock));
            account.setMigratedFrom(String.valueOf(legacyAppId));
            BusinessLoanAccount saved = loanAccounts.saveAndFlush(account);

            ScheduleRequest scheduleReq = new ScheduleRequest(
                principal, rate, rateBasis, InterestMethod.FLAT, tenure,
                RepaymentFrequency.DAILY, disbursedOn, null, false, false, null
            );
            ScheduleResult schedResult = scheduleService.write(LoanType.BUSINESS, saved.getId(), scheduleReq);
            saved.setTotalInterest(schedResult.interest().totalInterest());
            saved.setTotalReceivable(schedResult.interest().totalReceivable());
            saved.setInstalmentAmount(schedResult.instalmentAmount());
            saved.setInstalmentCount(schedResult.instalmentCount());
            saved.setStartDate(schedResult.startDate());
            saved.setEndDate(schedResult.endDate());
            loanAccounts.saveAndFlush(saved);

            PaymentMode disbMode = normalizePaymentMode(disb != null ? asString(disb.get("payment_method")) : "BANK_TRANSFER");
            journalService.postDisbursement(
                LoanType.BUSINESS, saved.getId(), principal,
                schedResult.interest().totalInterest(), disbMode, disbursedOn,
                "MIG-BL-DISB-" + legacyAppId
            );

            // Migrate penalties + waivers (linked via reversesChargeId per PostingSupport rule)
            int chargeCount = copyPenaltiesForLoan(legacyAppId, saved.getId(), disbursedOn, userMapByLegacyId);

            // Check transactions & reject loans with unsupported legacy PAYMENT_REVERSAL cleanly
            List<Map<String, Object>> txRows = jdbc.queryForList(
                "SELECT id, transaction_type, paid_amount, payment_method, reference_number, "
                    + "collected_by_user_id, allocated_agent_user_id, emi_only, COALESCE(create_date, update_date) AS tx_at "
                    + "FROM sn_legacy.loan_transaction "
                    + "WHERE loan_application_id = ? ORDER BY COALESCE(create_date, update_date) ASC, id ASC",
                legacyAppId
            );

            int reversalCount = 0;
            for (Map<String, Object> tx : txRows) {
                if ("PAYMENT_REVERSAL".equalsIgnoreCase(asString(tx.get("transaction_type")))) {
                    reversalCount++;
                }
            }
            if (reversalCount > 0) {
                throw new LoanQuarantineException("PAYMENT_REVERSAL_REVIEW");
            }

            LocalDate today = AppTime.today(clock);
            LocalDate lastReceiptDate = disbursedOn;
            int receiptsCount = 0;
            for (Map<String, Object> tx : txRows) {
                String txType = asString(tx.get("transaction_type"));
                if (!"PAYMENT_ADDED".equalsIgnoreCase(txType)) {
                    continue;
                }
                BigDecimal amt = asNullableBigDecimal(tx.get("paid_amount"));
                if (amt == null || amt.compareTo(BigDecimal.ZERO) <= 0) {
                    continue;
                }
                amt = Money.scale(amt);
                long txId = toLong(tx.get("id"));
                LocalDate txDate = Optional.ofNullable(toLocalDate(tx.get("tx_at"))).orElse(disbursedOn);
                if (txDate.isAfter(today)) {
                    txDate = today;
                }
                if (txDate.isAfter(lastReceiptDate)) {
                    lastReceiptDate = txDate;
                }

                PaymentMode mode = normalizePaymentMode(asString(tx.get("payment_method")));
                String ref = resolveUniqueReceiptRef(mode, asString(tx.get("reference_number")), txId, usedNonCashRefs);
                Long collectedBy = resolveStaffId(
                    asString(tx.get("collected_by_user_id")),
                    asString(tx.get("allocated_agent_user_id")),
                    userMapByLegacyId,
                    userMapByCode
                );
                boolean emiOnly = toBit(tx.get("emi_only")) == 1;

                MigrationReceiptCommand cmd = new MigrationReceiptCommand(
                    saved.getId(),
                    "MIG-BL-TXN-" + txId,
                    amt,
                    mode.name(),
                    ref,
                    emiOnly,
                    txDate,
                    collectedBy,
                    null,
                    null,
                    String.valueOf(txId)
                );
                postingService.replay(LoanType.BUSINESS, cmd);
                receiptsCount++;
                if (receiptsCount % 20 == 0) {
                    entityManager.flush();
                    entityManager.clear();
                }
            }
            entityManager.flush();
            entityManager.clear();

            BusinessLoanAccount reloaded = loanAccounts.findById(saved.getId()).orElse(saved);
            boolean closed = finalizeLoanStatus(reloaded, sched, lastReceiptDate);
            insertDisbursementAndAgentLinks(legacyAppId, targetAppId, reloaded.getId(), principal, disbursedOn, disb, disbMode, userMapByLegacyId, userMapByCode);
            upsertIdMap("BUSINESS_LOAN", legacyAppId, loanNumber, "sn_business", "loan_account", reloaded.getId());

            return new LoanMigrationOutcome(schedResult.instalmentCount(), chargeCount, receiptsCount, closed);
    }

    private int copyPenaltiesForLoan(long legacyAppId, Long loanId, LocalDate disbursedOn, Map<Long, Long> userMapByLegacyId) {
        List<Map<String, Object>> penalties = jdbc.queryForList(
            "SELECT id, penalty_amount, paid_amount, penalty_period, status, reason, create_date, update_date, update_by "
                + "FROM sn_legacy.penalty WHERE loan_application_id = ? ORDER BY id",
            legacyAppId
        );
        int inserted = 0;
        Set<String> usedPeriods = new HashSet<>();
        for (Map<String, Object> p : penalties) {
            BigDecimal penAmt = scaleMoney(asNullableBigDecimal(p.get("penalty_amount")), BigDecimal.ZERO);
            if (penAmt.compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }
            long penId = toLong(p.get("id"));
            String rawPeriod = Optional.ofNullable(trimMax(asString(p.get("penalty_period")), 20)).orElse("PEN-" + penId);
            String periodKey = usedPeriods.add(rawPeriod) ? rawPeriod : trimMax(rawPeriod + "-" + penId, 20);
            LocalDate chargedOn = Optional.ofNullable(toLocalDate(p.get("create_date"))).orElse(disbursedOn);
            String status = asString(p.get("status"));
            BigDecimal paidAmt = scaleMoney(asNullableBigDecimal(p.get("paid_amount")), BigDecimal.ZERO);

            boolean isWaived = status != null && status.toUpperCase(Locale.ROOT).contains("WAIVED");
            if (isWaived && paidAmt.compareTo(BigDecimal.ZERO) > 0 && paidAmt.compareTo(penAmt) < 0) {
                // Split partially paid then waived penalty so receipt replay pays paidAmt cleanly while waiver cancels remainder
                BusinessLoanCharge paidPart = new BusinessLoanCharge();
                paidPart.setLoanId(loanId);
                paidPart.setChargeType(ChargeType.PENALTY);
                paidPart.setPeriodKey(trimMax(periodKey + "-P", 20));
                paidPart.setAmount(paidAmt);
                paidPart.setReason(trimMax(asString(p.get("reason")), 500));
                paidPart.setChargedOn(chargedOn);
                loanCharges.saveAndFlush(paidPart);
                inserted++;

                BigDecimal waivedAmt = Money.scale(penAmt.subtract(paidAmt));
                BusinessLoanCharge waivedPart = new BusinessLoanCharge();
                waivedPart.setLoanId(loanId);
                waivedPart.setChargeType(ChargeType.PENALTY);
                waivedPart.setPeriodKey(periodKey);
                waivedPart.setAmount(waivedAmt);
                waivedPart.setReason(trimMax(asString(p.get("reason")), 500));
                waivedPart.setChargedOn(chargedOn);
                BusinessLoanCharge savedWaivedPart = loanCharges.saveAndFlush(waivedPart);
                inserted++;

                saveWaiver(loanId, savedWaivedPart.getId(), waivedAmt, p, chargedOn, userMapByLegacyId);
                inserted++;
                continue;
            }

            BusinessLoanCharge charge = new BusinessLoanCharge();
            charge.setLoanId(loanId);
            charge.setChargeType(ChargeType.PENALTY);
            charge.setPeriodKey(periodKey);
            charge.setAmount(penAmt);
            charge.setReason(trimMax(asString(p.get("reason")), 500));
            charge.setChargedOn(chargedOn);
            BusinessLoanCharge savedCharge = loanCharges.saveAndFlush(charge);
            inserted++;

            if (isWaived) {
                saveWaiver(loanId, savedCharge.getId(), penAmt, p, chargedOn, userMapByLegacyId);
                inserted++;
            }
        }
        return inserted;
    }

    private void saveWaiver(
        Long loanId,
        Long reversedChargeId,
        BigDecimal positiveAmount,
        Map<String, Object> penaltyRow,
        LocalDate chargedOn,
        Map<Long, Long> userMapByLegacyId
    ) {
        BusinessLoanCharge waiver = new BusinessLoanCharge();
        waiver.setLoanId(loanId);
        waiver.setChargeType(ChargeType.WAIVER);
        waiver.setReversesChargeId(reversedChargeId);
        waiver.setAmount(Money.scale(positiveAmount).negate());
        waiver.setChargedOn(Optional.ofNullable(toLocalDate(penaltyRow.get("update_date"))).orElse(chargedOn));
        Long rawApprover = penaltyRow.get("update_by") != null ? toLong(penaltyRow.get("update_by")) : null;
        waiver.setApprovedBy(rawApprover != null ? userMapByLegacyId.getOrDefault(rawApprover, SystemUser.ID) : SystemUser.ID);
        waiver.setReason(Optional.ofNullable(trimMax(asString(penaltyRow.get("reason")), 500)).orElse("Legacy waiver"));
        loanCharges.saveAndFlush(waiver);
    }

    private boolean finalizeLoanStatus(BusinessLoanAccount loan, Map<String, Object> sched, LocalDate lastReceiptDate) {
        DuesResponse dues = postingService.dues(LoanType.BUSINESS, loan.getId(), AppTime.today(clock), null, false);
        String legacyStatus = sched != null ? asString(sched.get("status")) : null;

        LoanStatus finalStatus = LoanStatus.ACTIVE;
        if (dues.maxCollectible().compareTo(BigDecimal.ZERO) == 0) {
            finalStatus = LoanStatus.CLOSED;
        } else if ("FORECLOSED".equalsIgnoreCase(legacyStatus)) {
            finalStatus = LoanStatus.FORECLOSED;
        }

        if (finalStatus != LoanStatus.ACTIVE) {
            loan.setStatus(finalStatus);
            loan.setClosedOn(lastReceiptDate);
            loan.setStatusChangedAt(AppTime.now(clock));
            loanAccounts.saveAndFlush(loan);

            BusinessLoanStatusHistory hist = new BusinessLoanStatusHistory();
            hist.setLoanId(loan.getId());
            hist.setFromStatus(LoanStatus.ACTIVE);
            hist.setToStatus(finalStatus);
            hist.setChangedAt(AppTime.now(clock));
            hist.setChangedBy(SystemUser.ID);
            hist.setReason("T-13 migrated loan finalized (" + finalStatus.name() + ")");
            statusHistory.saveAndFlush(hist);
            return true;
        }
        return false;
    }

    private void insertDisbursementAndAgentLinks(
        long legacyAppId,
        Long targetAppId,
        Long loanId,
        BigDecimal principal,
        LocalDate disbursedOn,
        Map<String, Object> disb,
        PaymentMode disbMode,
        Map<Long, Long> userMapByLegacyId,
        Map<String, Long> userMapByCode
    ) {
        Integer disbExists = jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_business.disbursement WHERE application_id = ?",
            Integer.class,
            targetAppId
        );
        if (disbExists != null && disbExists == 0) {
            Long collectorId = resolveStaffId(
                disb != null ? asString(disb.get("collection_agent_user_id")) : null,
                disb != null && disb.get("agent_id") != null ? String.valueOf(disb.get("agent_id")) : null,
                userMapByLegacyId,
                userMapByCode
            );
            String ref = disb != null ? trimMax(asString(disb.get("transaction_reference")), 80) : null;
            jdbc.update(
                "INSERT INTO sn_business.disbursement "
                    + "(application_id, loan_id, disbursed_amount, disbursed_on, mode, reference, collection_agent_user_id, created_at, created_by) "
                    + "VALUES (?, ?, ?, ?, ?, ?, ?, NOW(3), 1)",
                targetAppId, loanId, principal, Date.valueOf(disbursedOn), disbMode.name(), ref, collectorId
            );
        }

        Integer acaExists = jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_business.agent_loan_assignment WHERE loan_id = ?",
            Integer.class,
            loanId
        );
        if (acaExists != null && acaExists == 0) {
            List<Map<String, Object>> acaRows = jdbc.queryForList(
                "SELECT id, agent_user_id, allocation_type, valid_from, valid_to, ended_at, end_reason, assigned_by, ended_by "
                    + "FROM sn_legacy.agent_customer_assignments WHERE loan_application_id = ? ORDER BY id",
                legacyAppId
            );
            for (int i = 0; i < acaRows.size(); i++) {
                Map<String, Object> row = acaRows.get(i);
                Long agentId = resolveStaffId(asString(row.get("agent_user_id")), null, userMapByLegacyId, userMapByCode);
                String kind = "TEMPORARY".equalsIgnoreCase(asString(row.get("allocation_type"))) ? "TEMPORARY" : "PERMANENT";
                LocalDate start = Optional.ofNullable(toLocalDate(row.get("valid_from"))).orElse(disbursedOn);
                LocalDate rawEnd = Optional.ofNullable(toLocalDate(row.get("ended_at"))).orElse(toLocalDate(row.get("valid_to")));
                LocalDate minEnd = start.minusDays(1);
                LocalDate validEnd = rawEnd != null && rawEnd.isBefore(minEnd) ? minEnd : rawEnd;
                LocalDate plannedEnd = "TEMPORARY".equals(kind)
                    ? (validEnd != null && !validEnd.isBefore(start) ? validEnd : start)
                    : null;
                boolean isLast = (i == acaRows.size() - 1);
                boolean isEnded = row.get("ended_at") != null || validEnd != null || !isLast;
                LocalDate finalEndDate = isEnded ? Optional.ofNullable(validEnd).orElse(start) : null;
                Timestamp endedAtTs = null;
                Long endedBy = null;
                String endReason = null;
                if (isEnded) {
                    Object rawEndedAt = row.get("ended_at");
                    endedAtTs = rawEndedAt instanceof Timestamp ts ? ts : Timestamp.valueOf(finalEndDate.atStartOfDay());
                    endedBy = row.get("ended_by") != null
                        ? resolveStaffId(asString(row.get("ended_by")), null, userMapByLegacyId, userMapByCode)
                        : 1L;
                    String rawReason = trimMax(asString(row.get("end_reason")), 20);
                    endReason = Set.of("MOVED", "REMOVED", "REVERTED", "COVER_ENDED", "LOAN_CLOSED", "MIGRATED")
                        .contains(rawReason != null ? rawReason.toUpperCase() : "")
                        ? rawReason.toUpperCase()
                        : "MIGRATED";
                }
                Long createdBy = resolveStaffId(asString(row.get("assigned_by")), null, userMapByLegacyId, userMapByCode);
                String migratedFrom = "agent_customer_assignments:" + row.get("id");
                jdbc.update(
                    "INSERT INTO sn_business.agent_loan_assignment "
                        + "(loan_id, agent_user_id, kind, start_date, end_date, planned_end_date, reason, "
                        + "ended_at, ended_by, end_reason, migrated_from, created_at, created_by) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NOW(3), ?)",
                    loanId, agentId, kind, Date.valueOf(start),
                    finalEndDate != null ? Date.valueOf(finalEndDate) : null,
                    plannedEnd != null ? Date.valueOf(plannedEnd) : null,
                    trimMax(asString(row.get("end_reason")), 200),
                    endedAtTs, endedBy, endReason, migratedFrom, createdBy
                );
            }
        }
    }

    private Long findBlProductId() {
        return jdbc.queryForObject("SELECT id FROM sn_core.loan_product WHERE code = 'BL-STD'", Long.class);
    }

    private LocalDate loadLegacyPenaltyStartDate() {
        List<String> months = jdbc.queryForList(
            "SELECT JSON_UNQUOTE(JSON_EXTRACT(after_json, '$.penaltyJobStartMonth.business')) "
                + "FROM sn_core.audit_log WHERE schema_name = 'sn_core' AND table_name = 'loan_product' "
                + "AND action = 'SETTING' ORDER BY id DESC LIMIT 1",
            String.class
        );
        if (!months.isEmpty() && months.get(0) != null && !months.get(0).isBlank() && !"null".equals(months.get(0))) {
            try {
                return YearMonth.parse(months.get(0).trim()).atDay(1);
            } catch (RuntimeException ignored) {
                return null;
            }
        }
        return null;
    }

    private Map<Long, Long> loadIdMap(String kind) {
        Map<Long, Long> map = new HashMap<>();
        for (Map<String, Object> row : jdbc.queryForList(
            "SELECT legacy_id, target_id FROM sn_legacy.migration_id_map WHERE entity_kind = ?", kind
        )) {
            map.put(toLong(row.get("legacy_id")), toLong(row.get("target_id")));
        }
        return map;
    }

    private Map<String, Long> loadUserCodeMap() {
        Map<String, Long> map = new HashMap<>();
        for (Map<String, Object> row : jdbc.queryForList(
            "SELECT legacy_code, target_id FROM sn_legacy.migration_id_map WHERE entity_kind = 'USER' AND legacy_code IS NOT NULL"
        )) {
            map.put(String.valueOf(row.get("legacy_code")).trim(), toLong(row.get("target_id")));
        }
        return map;
    }

    private Map<Long, String> loadBranchCodes() {
        Map<Long, String> map = new HashMap<>();
        for (Map<String, Object> row : jdbc.queryForList("SELECT id, code FROM sn_core.branch")) {
            map.put(toLong(row.get("id")), String.valueOf(row.get("code")));
        }
        return map;
    }

    private Map<Long, Map<String, Object>> indexByAppId(String sql) {
        Map<Long, Map<String, Object>> out = new HashMap<>();
        for (Map<String, Object> row : jdbc.queryForList(sql)) {
            Object key = row.get("loan_application_id");
            if (key != null) {
                out.put(toLong(key), row);
            }
        }
        return out;
    }

    private void insertTeleRow(Long targetAppId, String person, int attempt, LocalDate callDate, String rawStatus, String remarks) {
        String norm = switch (String.valueOf(rawStatus).trim().toUpperCase(Locale.ROOT)) {
            case "VERIFIED", "APPROVED", "OK" -> "VERIFIED";
            case "UNREACHABLE" -> "UNREACHABLE";
            case "REFUSED" -> "REFUSED";
            case "CALL_BACK", "CALLBACK" -> "CALL_BACK";
            default -> "NOT_VERIFIED";
        };
        jdbc.update(
            "INSERT INTO sn_business.tele_verification "
                + "(application_id, person, attempt_no, call_date, result, remarks, created_at, created_by) "
                + "VALUES (?, ?, ?, ?, ?, ?, NOW(3), 1)",
            targetAppId, person, attempt, Date.valueOf(callDate), norm, trimMax(remarks, 500)
        );
    }

    private void upsertIdMap(String kind, long legacyId, String code, String schema, String table, Long targetId) {
        jdbc.update(
            "INSERT INTO sn_legacy.migration_id_map "
                + "(entity_kind, legacy_id, legacy_code, target_schema, target_table, target_id, updated_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, NOW(3)) "
                + "ON DUPLICATE KEY UPDATE legacy_code = VALUES(legacy_code), target_id = VALUES(target_id), updated_at = NOW(3)",
            kind, legacyId, trimMax(code, 64), schema, table, targetId
        );
    }

    private Long startRun() {
        jdbc.update(
            "INSERT INTO sn_legacy.migration_run (step_name, mode, started_at, status) VALUES (?, ?, NOW(3), 'RUNNING')",
            STEP_NAME, MODE_FULL
        );
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    private void finishRun(Long runId, String status, String countsJson, String error) {
        jdbc.update(
            "UPDATE sn_legacy.migration_run SET finished_at = NOW(3), status = ?, counts_json = ?, error_summary = ? WHERE id = ?",
            status, countsJson, trimMax(error, 1000), runId
        );
    }

    private void recordDiff(Long runId, String loanType, String kind, String legacyKey, String figure, String legacyVal, String newVal, String diff) {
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
            runId, loanType, kind, legacyKey, figure, trimMax(legacyVal, 255), trimMax(newVal, 255), trimMax(diff, 255), status, chosenSource, trimMax(reason, 500)
        );
    }

    private static BigDecimal resolveRate(Map<String, Object> sched, Map<String, Object> app, ProductTerms terms) {
        BigDecimal candidate = sched != null ? asNullableBigDecimal(sched.get("interest_rate_input")) : null;
        if (candidate == null) {
            candidate = asNullableBigDecimal(app.get("interest_rate"));
        }
        if (candidate == null || candidate.compareTo(BigDecimal.ZERO) <= 0) {
            candidate = terms.interestRate();
        }
        return candidate;
    }

    private static RateBasis resolveRateBasis(Map<String, Object> sched, Map<String, Object> app, ProductTerms terms) {
        BigDecimal schedRate = sched != null ? asNullableBigDecimal(sched.get("interest_rate_input")) : null;
        BigDecimal appRate = asNullableBigDecimal(app.get("interest_rate"));
        if ((schedRate == null || schedRate.compareTo(BigDecimal.ZERO) <= 0)
            && (appRate == null || appRate.compareTo(BigDecimal.ZERO) <= 0)) {
            return RateBasis.valueOf(terms.rateBasis().name());
        }
        String raw = sched != null ? asString(sched.get("interest_basis")) : null;
        if (raw == null || raw.isBlank()) {
            raw = asString(app.get("interest_basis"));
        }
        if (raw != null && !raw.isBlank()) {
            try {
                return RateBasis.valueOf(raw.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ignored) {
                // fallback to product default below
            }
        }
        return RateBasis.valueOf(terms.rateBasis().name());
    }

    private static int resolveTenure(Map<String, Object> sched, Map<String, Object> app) {
        Object t = sched != null ? sched.get("tenure") : null;
        if (t == null) {
            t = app.get("tenure_months");
        }
        int val = t instanceof Number n ? n.intValue() : 12;
        return val > 0 ? val : 12;
    }

    private static String normalizeStageCode(String raw, boolean isDisbursed) {
        if (isDisbursed) {
            return "DISBURSEMENT";
        }
        String up = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
        if (up.contains("DOC")) return "DOCUMENTS";
        if (up.contains("TELE")) return "TELE_VERIFICATION";
        if (up.contains("FEE")) return "FEE";
        if (up.contains("SHOP")) return "SHOP_VERIFICATION";
        if (up.contains("DISB")) return "DISBURSEMENT";
        return "APPLY";
    }

    private static String normalizeStageStatus(String raw, boolean isDisbursed) {
        if (isDisbursed) {
            return "DONE";
        }
        String up = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
        return switch (up) {
            case "DONE", "APPROVED", "COMPLETED" -> "DONE";
            case "SENT_BACK", "CORRECTION" -> "SENT_BACK";
            case "FAILED", "REJECTED" -> "FAILED";
            default -> "PENDING";
        };
    }

    private static String resolveApplicationStatus(String rawStage, String rawStageStatus, boolean isDisbursed) {
        if (isDisbursed) {
            return "DISBURSED";
        }
        String st = rawStageStatus == null ? "" : rawStageStatus.trim().toUpperCase(Locale.ROOT);
        String sg = rawStage == null ? "" : rawStage.trim().toUpperCase(Locale.ROOT);
        if (st.contains("REJECT") || sg.contains("REJECT")) return "REJECTED";
        if ("APPROVED".equals(st)) return "APPROVED";
        return "IN_PROGRESS";
    }

    private static PaymentMode normalizePaymentMode(String raw) {
        if (raw == null || raw.isBlank()) {
            return PaymentMode.CASH;
        }
        try {
            return PaymentMode.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return PaymentMode.CASH;
        }
    }

    private static String resolveUniqueReceiptRef(PaymentMode mode, String rawRef, long txId, Set<String> usedNonCashRefs) {
        if (mode == PaymentMode.CASH) {
            return null;
        }
        String cleaned = trimMax(rawRef, 50);
        if (cleaned == null || cleaned.isBlank()) {
            cleaned = "MIG-REF-" + txId;
        }
        String key = mode.name() + "|" + cleaned;
        if (usedNonCashRefs.contains(key)) {
            cleaned = trimMax(cleaned, 36) + "-" + txId;
            key = mode.name() + "|" + cleaned;
        }
        usedNonCashRefs.add(key);
        return cleaned;
    }

    private static Long resolveStaffId(
        String primaryKey,
        String fallbackKey,
        Map<Long, Long> userMapByLegacyId,
        Map<String, Long> userMapByCode
    ) {
        Long resolved = lookupStaffKey(primaryKey, userMapByLegacyId, userMapByCode);
        if (resolved == null) {
            resolved = lookupStaffKey(fallbackKey, userMapByLegacyId, userMapByCode);
        }
        return resolved != null ? resolved : SystemUser.ID;
    }

    private static Long lookupStaffKey(String key, Map<Long, Long> byId, Map<String, Long> byCode) {
        if (key == null || key.isBlank()) {
            return null;
        }
        String trimmed = key.trim();
        Long direct = byCode.get(trimmed);
        if (direct != null) {
            return direct;
        }
        try {
            return byId.get(Long.parseLong(trimmed));
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static String extractErrorCode(Throwable ex) {
        Throwable cur = ex;
        while (cur != null) {
            if (cur instanceof LoanQuarantineException q) {
                return q.code;
            }
            if (cur.getMessage() != null && !cur.getMessage().isBlank()) {
                String msg = cur.getMessage().trim();
                if (msg.contains("exceeds max collectible cap") || msg.contains("No dues remain")) {
                    return "AMOUNT_EXCEEDS_DUE";
                }
                if (msg.contains("before disbursement")) {
                    return "DATE_BEFORE_DISBURSEMENT";
                }
                if (msg.contains("future")) {
                    return "DATE_IN_FUTURE";
                }
            }
            if (cur.getCause() == null) {
                String cls = cur.getClass().getSimpleName();
                String m = cur.getMessage() == null ? "" : cur.getMessage().replaceAll("[\\r\\n]+", " ").trim();
                return trimMax(cls + ":" + m, 64);
            }
            cur = cur.getCause();
        }
        return "REPLAY_ERROR";
    }

    private static BigDecimal scaleMoney(BigDecimal candidate, BigDecimal fallback) {
        if (candidate == null) {
            return Money.scale(fallback != null ? fallback : BigDecimal.ZERO);
        }
        return Money.scale(candidate);
    }

    private static BigDecimal asBigDecimal(Object val) {
        BigDecimal d = asNullableBigDecimal(val);
        return d != null ? d : BigDecimal.ZERO;
    }

    private static BigDecimal asNullableBigDecimal(Object val) {
        if (val == null) return null;
        if (val instanceof BigDecimal bd) return bd;
        if (val instanceof Number n) return new BigDecimal(n.toString());
        return new BigDecimal(String.valueOf(val).trim());
    }

    private static long toLong(Object val) {
        return val instanceof Number n ? n.longValue() : Long.parseLong(String.valueOf(val).trim());
    }

    private static int toBit(Object val) {
        if (val instanceof Boolean b) return b ? 1 : 0;
        if (val instanceof Number n) return n.intValue() != 0 ? 1 : 0;
        return 0;
    }

    private static String asString(Object val) {
        return val == null ? null : String.valueOf(val);
    }

    private static String trimMax(String raw, int max) {
        if (raw == null) return null;
        String s = raw.trim();
        if (s.isEmpty()) return null;
        return s.length() > max ? s.substring(0, max) : s;
    }

    private static LocalDate toLocalDate(Object val) {
        if (val == null) return null;
        if (val instanceof Date d) return d.toLocalDate();
        if (val instanceof Timestamp ts) return ts.toLocalDateTime().toLocalDate();
        if (val instanceof LocalDate ld) return ld;
        if (val instanceof LocalDateTime ldt) return ldt.toLocalDate();
        String s = String.valueOf(val).trim();
        return s.length() >= 10 ? LocalDate.parse(s.substring(0, 10)) : LocalDate.parse(s);
    }

    private static String normalizePhone(String raw) {
        if (raw == null) return null;
        String digits = raw.replaceAll("\\D", "");
        if (digits.length() == 12 && digits.startsWith("91")) digits = digits.substring(2);
        else if (digits.length() == 11 && digits.startsWith("0")) digits = digits.substring(1);
        return digits.matches("^[6-9]\\d{9}$") ? digits : null;
    }

    private static String normalizeAadhaar(String raw) {
        if (raw == null) return null;
        String digits = raw.replaceAll("\\D", "");
        return digits.matches("^\\d{12}$") ? digits : null;
    }

    private static String toJson(Map<String, Object> counts) {
        StringBuilder sb = new StringBuilder("{");
        boolean first = true;
        for (Map.Entry<String, Object> e : counts.entrySet()) {
            if (!first) sb.append(',');
            first = false;
            sb.append('"').append(e.getKey()).append("\":").append(e.getValue());
        }
        return sb.append('}').toString();
    }

    private record LoanMigrationOutcome(int installments, int charges, int receipts, boolean closed) {
    }

    private static final class LoanQuarantineException extends RuntimeException {
        private final String code;

        private LoanQuarantineException(String code) {
            super(code);
            this.code = code;
        }
    }
}
