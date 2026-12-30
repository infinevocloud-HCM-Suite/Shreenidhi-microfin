package com.shreenidhi.microfin.business.migration;

import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.toLong;
import static com.shreenidhi.microfin.ledger.migration.LedgerMigrationHelper.safeErrorCode;

import com.shreenidhi.microfin.business.migration.BusinessLoanReplaySupport.LoanMigrationOutcome;
import com.shreenidhi.microfin.business.migration.BusinessLoanReplaySupport.ReplaySources;
import com.shreenidhi.microfin.business.migration.BusinessStageCopier.StageColumns;
import com.shreenidhi.microfin.common.migration.MigrationJdbcSupport;
import com.shreenidhi.microfin.common.migration.MigrationSkipException;
import com.shreenidhi.microfin.common.security.JobActor;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.core.products.ProductCatalog;
import com.shreenidhi.microfin.core.products.ProductCatalog.ProductTerms;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
 * Orchestrates T-45 Part B offline business-loan migration: applications, stage records, loan accounts,
 * schedules, penalties, receipts, reversals, foreclosures, and agent assignments (one transaction per loan).
 */
@Slf4j
@Service
@Profile("migration")
@RequiredArgsConstructor
public class BusinessLoanMigrationService {

    private static final String STEP_NAME = "04-loans-replay";
    private static final String MODE_FULL = "FULL";

    private final JdbcTemplate jdbc;
    private final PlatformTransactionManager txManager;
    private final ProductCatalog productCatalog;
    private final MigrationJdbcSupport support;
    private final BusinessStageCopier stageCopier;
    private final BusinessLoanReplaySupport replaySupport;

    /** Runs full idempotent migration of legacy business applications and disbursed loans. */
    public Map<String, Object> migrateBusinessLoans() {
        Long runId = support.startRun(STEP_NAME, MODE_FULL);
        JobActor.set(SystemUser.ID);
        try {
            Map<String, Object> counts = execute(runId);
            support.finishRun(runId, "SUCCESS", counts, null);
            log.info("T-45 business loan migration finished: {}", counts);
            return counts;
        } catch (RuntimeException ex) {
            String code = safeErrorCode(ex);
            support.finishRun(runId, "FAILED", null, code);
            log.error("T-45 business loan migration failed: {}", code);
            throw ex;
        } finally {
            JobActor.clear();
        }
    }

    private Map<String, Object> execute(Long runId) {
        Long productId = support.findBlProductId();
        ProductTerms productTerms = productCatalog.termsOf(productId);
        StageColumns stageCols = stageCopier.probeStageColumns();
        ReplaySources replaySources = replaySupport.probeSources();

        Map<Long, Long> branchMap = support.loadIdMap("BRANCH");
        Map<Long, String> branchCodes = support.loadBranchCodes();
        Map<Long, Long> customerMap = support.loadIdMap("CUSTOMER");
        Map<Long, Long> userMapByLegacyId = support.loadIdMap("USER");
        Map<String, Long> userMapByCode = support.loadUserCodeMap();

        Set<String> alreadyMigratedLoans = new HashSet<>(jdbc.queryForList(
            "SELECT migrated_from FROM sn_business.loan_account WHERE migrated_from IS NOT NULL", String.class));
        Set<String> committedNonCashRefs = new HashSet<>(jdbc.queryForList(
            "SELECT CONCAT(mode, '|', reference) FROM sn_business.loan_receipt WHERE reference IS NOT NULL",
            String.class));

        List<Map<String, Object>> legacyApps = jdbc.queryForList(
            "SELECT id, branch_id, customer_id, loan_amount, existing_loan_amount, loan_purpose, "
                + "business_address, current_stage, stage_status, submission_date, rejection_reason, "
                + "interest_basis, interest_rate, tenure_months, rate_set_by, created_by_user_id "
                + "FROM sn_legacy.loan_applications ORDER BY id");

        Map<Long, Map<String, Object>> latestSchedByApp = new HashMap<>();
        for (Map<String, Object> s : jdbc.queryForList(
            "SELECT id, loan_application_id, disbursed_amount, disbursed_date, interest_amount, "
                + "total_amount, interest_basis, interest_rate_input, interest_rate, tenure, status, "
                + "loan_start_date, loan_end_date FROM sn_legacy.loan_schedule ORDER BY id")) {
            if (s.get("loan_application_id") != null) {
                latestSchedByApp.put(toLong(s.get("loan_application_id")), s);
            }
        }
        Map<Long, List<Map<String, Object>>> disbRowsByApp = support.groupByAppId(
            "SELECT id, loan_application_id, agent_id, disbursed_amount, disbursement_date, "
                + "payment_method, transaction_reference, collection_agent_user_id "
                + "FROM sn_legacy.disbursement_records ORDER BY id");

        TransactionTemplate perLoanTx = new TransactionTemplate(txManager);
        perLoanTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

        int appsCopied = 0;
        int loansMigrated = 0;
        int loansSkippedExisting = 0;
        int loansQuarantined = 0;
        int installments = 0;
        int charges = 0;
        int receipts = 0;
        int reversals = 0;
        int foreclosed = 0;
        int closed = 0;

        int processed = 0;
        for (Map<String, Object> app : legacyApps) {
            processed++;
            if (processed % 50 == 0) {
                log.info("T-45 progress: {}/{} applications (migrated={}, quarantined={})",
                    processed, legacyApps.size(), loansMigrated, loansQuarantined);
            }
            long legacyAppId = toLong(app.get("id"));
            String legacyKey = "APP-" + legacyAppId;

            Long targetBranchId = branchMap.get(toLong(app.get("branch_id")));
            Long targetCustomerId = customerMap.get(toLong(app.get("customer_id")));
            if (targetBranchId == null || targetCustomerId == null) {
                support.recordDiff(runId, "BUSINESS", "LOAN_PREREQ_MISSING", legacyKey,
                    targetCustomerId == null ? "customer_id" : "branch_id",
                    "MISSING", "SKIPPED", "MISSING_PREREQ");
                loansQuarantined++;
                continue;
            }

            Map<String, Object> sched = latestSchedByApp.get(legacyAppId);
            List<Map<String, Object>> disbRows = disbRowsByApp.getOrDefault(legacyAppId, List.of());
            boolean isDisbursed = sched != null || !disbRows.isEmpty();
            String branchCode = branchCodes.getOrDefault(targetBranchId, "B000");

            Long targetAppId;
            try {
                targetAppId = perLoanTx.execute(status -> stageCopier.upsertApplicationAndStages(
                    runId, legacyAppId, legacyKey, app, sched, isDisbursed,
                    targetCustomerId, targetBranchId, branchCode, productId, productTerms, stageCols
                ));
            } catch (RuntimeException ex) {
                String code = safeErrorCode(ex);
                support.recordDiff(runId, "BUSINESS", "APP_CONFLICT", legacyKey, "insert", "INVALID", "SKIPPED", code);
                loansQuarantined++;
                log.warn("T-45 skipped application {} reason={}", legacyKey, code);
                continue;
            }
            if (targetAppId == null) {
                loansQuarantined++;
                continue;
            }
            appsCopied++;

            if (!isDisbursed) {
                continue;
            }
            String migStr = String.valueOf(legacyAppId);
            if (alreadyMigratedLoans.contains(migStr)) {
                loansSkippedExisting++;
                continue;
            }

            Set<String> pendingRefs = new HashSet<>();
            try {
                LoanMigrationOutcome out = perLoanTx.execute(status -> replaySupport.replayLoan(
                    legacyAppId, targetAppId, targetCustomerId, targetBranchId, branchCode,
                    productId, app, sched, disbRows, userMapByLegacyId, userMapByCode,
                    committedNonCashRefs, pendingRefs, replaySources, runId
                ));
                if (out != null) {
                    committedNonCashRefs.addAll(pendingRefs);
                    alreadyMigratedLoans.add(migStr);
                    loansMigrated++;
                    installments += out.installments();
                    charges += out.charges();
                    receipts += out.receipts();
                    reversals += out.reversals();
                    if (out.foreclosed()) {
                        foreclosed++;
                    }
                    if (out.closed()) {
                        closed++;
                    }
                }
            } catch (MigrationSkipException ex) {
                support.recordDiff(runId, "BUSINESS", ex.entityKind(), legacyKey,
                    ex.figure(), ex.legacyValue(), "QUARANTINED", ex.diffCode());
                loansQuarantined++;
                log.warn("T-45 quarantined {} reason={}", legacyKey, ex.diffCode());
            } catch (RuntimeException ex) {
                String code = safeErrorCode(ex);
                support.recordDiff(runId, "BUSINESS", "LOAN_REPLAY_CONFLICT", legacyKey,
                    code, "INVALID", "QUARANTINED", code);
                loansQuarantined++;
                log.warn("T-45 quarantined {} reason={}", legacyKey, code);
                if ("DB_ERROR".equals(code)) {
                    Throwable root = ex;
                    while (root.getCause() != null && root.getCause() != root) {
                        root = root.getCause();
                    }
                    // Diagnostic only: class and message with digit runs masked, so no identifier or amount is logged.
                    log.warn("T-45 DB_ERROR detail {}: {}", root.getClass().getSimpleName(),
                        String.valueOf(root.getMessage()).replaceAll("[0-9]{3,}", "#"));
                }
            }
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("applicationsProcessed", legacyApps.size());
        result.put("appsCopied", appsCopied);
        result.put("loansMigrated", loansMigrated);
        result.put("loansSkippedExisting", loansSkippedExisting);
        result.put("loansQuarantined", loansQuarantined);
        result.put("installmentsGenerated", installments);
        result.put("chargesReplayed", charges);
        result.put("receiptsReplayed", receipts);
        result.put("reversalsReplayed", reversals);
        result.put("loansForeclosed", foreclosed);
        result.put("loansClosed", closed);
        return result;
    }
}
