package com.shreenidhi.microfin.group.migration;

import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.asString;
import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.toLong;
import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.trimMax;
import static com.shreenidhi.microfin.ledger.migration.LedgerMigrationHelper.safeErrorCode;

import com.shreenidhi.microfin.common.migration.MigrationJdbcSupport;
import com.shreenidhi.microfin.common.migration.MigrationSkipException;
import com.shreenidhi.microfin.common.security.JobActor;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.core.products.ProductCatalog;
import com.shreenidhi.microfin.core.products.ProductCatalog.ProductTerms;
import com.shreenidhi.microfin.group.migration.GroupEventCollector.ReplaySources;
import com.shreenidhi.microfin.group.migration.GroupLoanReplaySupport.LoanMigrationOutcome;
import com.shreenidhi.microfin.group.migration.GroupStageRecordCopier.GroupLoanColumns;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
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
 * Orchestrates T-14 offline group-loan migration ({@code 04b-group-loans-replay}): group applications,
 * tele-verification calls, processing fees, loan accounts, schedules, penalties, waivers, receipts, and
 * foreclosures (one transaction per loan).
 */
@Slf4j
@Service
@Profile("migration")
@RequiredArgsConstructor
public class GroupLoanMigrationService {

    private static final String STEP_NAME = "04b-group-loans-replay";
    private static final String MODE_FULL = "FULL";

    private final JdbcTemplate jdbc;
    private final PlatformTransactionManager txManager;
    private final ProductCatalog productCatalog;
    private final MigrationJdbcSupport support;
    private final GroupApplicationCopier applicationCopier;
    private final GroupEventCollector eventCollector;
    private final GroupLoanReplaySupport replaySupport;

    /** Runs full idempotent migration of legacy group loan applications and disbursed loans. */
    public Map<String, Object> migrateGroupLoans() {
        Long runId = support.startRun(STEP_NAME, MODE_FULL);
        JobActor.set(SystemUser.ID);
        try {
            Map<String, Object> counts = execute(runId);
            support.finishRun(runId, "SUCCESS", counts, null);
            log.info("T-14 group loan migration finished: {}", counts);
            return counts;
        } catch (RuntimeException ex) {
            String code = safeErrorCode(ex);
            support.finishRun(runId, "FAILED", null, code);
            log.error("T-14 group loan migration failed: {}", code);
            throw ex;
        } finally {
            JobActor.clear();
        }
    }

    private Map<String, Object> execute(Long runId) {
        if (!support.tableExists("sn_legacy", "member_loans")) {
            return emptyCounts();
        }

        Long productId = support.findProductId("GL-STD");
        ProductTerms productTerms = productCatalog.termsOf(productId);
        List<Integer> productTenures = productCatalog.tenuresFor(productId, productTerms.maxAmount());
        int fallbackTenure = productTenures.isEmpty() ? 1 : Math.max(1, productTenures.get(0));
        Set<String> validGroupStages = loadValidGroupStages();
        GroupLoanColumns loanCols = applicationCopier.probeColumns();
        ReplaySources replaySources = eventCollector.probeSources();

        Map<String, Long> memberMap = support.loadIdMapByCode("MEMBER");
        Map<String, Long> centreMap = support.loadIdMapByCode("CENTRE");
        Map<Long, Long> branchByCentreId = loadCentreBranchMap();
        Map<Long, String> branchCodes = support.loadBranchCodes();
        Map<Long, Long> userMapByLegacyId = support.loadIdMap("USER");
        Map<String, Long> userMapByCode = support.loadUserCodeMap();

        Set<String> alreadyCopiedApps = new HashSet<>(jdbc.queryForList(
            "SELECT migrated_from FROM sn_group.member_loan_application WHERE migrated_from IS NOT NULL", String.class));
        Set<Long> openAppMemberIds = new HashSet<>(jdbc.queryForList(
            "SELECT member_id FROM sn_group.member_loan_application WHERE status IN ('IN_PROGRESS', 'APPROVED')", Long.class));
        Set<String> alreadyMigratedLoans = new HashSet<>(jdbc.queryForList(
            "SELECT migrated_from FROM sn_group.loan_account WHERE migrated_from IS NOT NULL", String.class));
        Set<String> committedNonCashRefs = new HashSet<>(jdbc.queryForList(
            "SELECT CONCAT(mode, '|', reference) FROM sn_group.loan_receipt WHERE reference IS NOT NULL",
            String.class));

        List<Map<String, Object>> legacyLoans = jdbc.queryForList(applicationCopier.buildMemberLoansSelect(loanCols));
        Map<String, List<Map<String, Object>>> disbByLoanCode = eventCollector.loadByMemberLoanKey(
            "loan_disbursement", replaySources.disbColumns(), "id");
        Map<String, List<Map<String, Object>>> emisByLoanCode = eventCollector.loadByMemberLoanKey(
            "loan_emi", replaySources.emiColumns(), "id");

        TransactionTemplate perLoanTx = new TransactionTemplate(txManager);
        perLoanTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

        int appsCopied = 0;
        int loansMigrated = 0;
        int loansSkippedExisting = 0;
        int loansQuarantined = 0;
        int installments = 0;
        int charges = 0;
        int receipts = 0;
        int foreclosed = 0;
        int closed = 0;

        int processed = 0;
        for (Map<String, Object> ml : legacyLoans) {
            processed++;
            if (processed % 50 == 0) {
                log.info("T-14 progress: {}/{} member loans (migrated={}, quarantined={})",
                    processed, legacyLoans.size(), loansMigrated, loansQuarantined);
            }
            long legacyId = toLong(ml.get("id"));
            String legacyKey = "ML-" + legacyId;
            String rawLoanCode = trimMax(asString(ml.get("member_loan_id")), 255);
            String finalLoanCode = rawLoanCode != null ? rawLoanCode : legacyKey;

            Long targetMemberId = memberMap.get(trimMax(asString(ml.get("member_id")), 64));
            Long targetCentreId = centreMap.get(trimMax(asString(ml.get("center_id")), 64));
            Long targetBranchId = targetCentreId == null ? null : branchByCentreId.get(targetCentreId);
            if (targetMemberId == null || targetCentreId == null || targetBranchId == null) {
                String missingFigure = targetMemberId == null ? "member_id" : "center_id";
                String reason = targetMemberId == null ? "MEMBER_SKIPPED_OR_MISSING" : "CENTRE_SKIPPED_OR_MISSING";
                support.recordDiff(runId, "GROUP", "LOAN_PREREQ_MISSING", legacyKey,
                    missingFigure, "MISSING", "SKIPPED", reason);
                loansQuarantined++;
                continue;
            }

            String rawStatus = trimMax(asString(ml.get("status_col")), 40);
            String upperStatus = rawStatus == null ? "" : rawStatus.toUpperCase(Locale.ROOT);
            boolean isDisbursed = !"APPLIED".equals(upperStatus) && !"REJECTED".equals(upperStatus);
            String branchCode = branchCodes.getOrDefault(targetBranchId, "B000");

            List<Map<String, Object>> disbRows = disbByLoanCode.getOrDefault(finalLoanCode, List.of());
            List<Map<String, Object>> emiRows = emisByLoanCode.getOrDefault(finalLoanCode, List.of());
            String migStr = String.valueOf(legacyId);

            if (!isDisbursed) {
                boolean isOpenApp = !"REJECTED".equals(upperStatus);
                if (isOpenApp && !alreadyCopiedApps.contains(migStr) && openAppMemberIds.contains(targetMemberId)) {
                    support.recordDiff(runId, "GROUP", "APP_CONFLICT", legacyKey,
                        "member_id", "DUPLICATE_OPEN", "SKIPPED", "MEMBER_HAS_OPEN_APPLICATION");
                    loansQuarantined++;
                    log.warn("T-14 skipped application {} reason=MEMBER_HAS_OPEN_APPLICATION", legacyKey);
                    continue;
                }
                try {
                    Long targetAppId = perLoanTx.execute(status -> applicationCopier.upsertApplicationAndStages(
                        runId, legacyId, legacyKey, finalLoanCode, ml, upperStatus, false,
                        targetMemberId, targetCentreId, targetBranchId, productId, productTerms, fallbackTenure,
                        validGroupStages, loanCols, disbRows, userMapByLegacyId, userMapByCode
                    ));
                    if (targetAppId != null) {
                        alreadyCopiedApps.add(migStr);
                        if (isOpenApp) {
                            openAppMemberIds.add(targetMemberId);
                        }
                        appsCopied++;
                    } else {
                        loansQuarantined++;
                    }
                } catch (MigrationSkipException ex) {
                    support.recordDiff(runId, "GROUP", ex.entityKind(), legacyKey,
                        ex.figure(), ex.legacyValue(), "SKIPPED", ex.diffCode());
                    loansQuarantined++;
                    log.warn("T-14 skipped application {} reason={}", legacyKey, ex.diffCode());
                } catch (RuntimeException ex) {
                    String code = safeErrorCode(ex);
                    support.recordDiff(runId, "GROUP", "APP_CONFLICT", legacyKey, "insert", "INVALID", "SKIPPED", code);
                    loansQuarantined++;
                    log.warn("T-14 skipped application {} reason={}", legacyKey, code);
                }
                continue;
            }

            if (alreadyMigratedLoans.contains(migStr)) {
                loansSkippedExisting++;
                appsCopied++;
                continue;
            }

            Set<String> pendingRefs = new HashSet<>();
            try {
                LoanMigrationOutcome out = perLoanTx.execute(status -> {
                    Long targetAppId = applicationCopier.upsertApplicationAndStages(
                        runId, legacyId, legacyKey, finalLoanCode, ml, upperStatus, true,
                        targetMemberId, targetCentreId, targetBranchId, productId, productTerms, fallbackTenure,
                        validGroupStages, loanCols, disbRows, userMapByLegacyId, userMapByCode
                    );
                    if (targetAppId == null) {
                        return null;
                    }
                    return replaySupport.replayLoan(
                        legacyId, finalLoanCode, targetAppId, targetMemberId, targetBranchId, branchCode,
                        productId, ml, upperStatus, disbRows, emiRows, userMapByLegacyId, userMapByCode,
                        committedNonCashRefs, pendingRefs, replaySources, runId
                    );
                });
                if (out != null) {
                    committedNonCashRefs.addAll(pendingRefs);
                    alreadyMigratedLoans.add(migStr);
                    appsCopied++;
                    loansMigrated++;
                    installments += out.installments();
                    charges += out.charges();
                    receipts += out.receipts();
                    if (out.foreclosed()) {
                        foreclosed++;
                    }
                    if (out.closed()) {
                        closed++;
                    }
                } else {
                    loansQuarantined++;
                }
            } catch (MigrationSkipException ex) {
                support.recordDiff(runId, "GROUP", ex.entityKind(), legacyKey,
                    ex.figure(), ex.legacyValue(), "QUARANTINED", ex.diffCode());
                loansQuarantined++;
                log.warn("T-14 quarantined {} reason={}", legacyKey, ex.diffCode());
            } catch (RuntimeException ex) {
                String code = safeErrorCode(ex);
                support.recordDiff(runId, "GROUP", "LOAN_REPLAY_CONFLICT", legacyKey,
                    code, "INVALID", "QUARANTINED", code);
                loansQuarantined++;
                log.warn("T-14 quarantined {} reason={}", legacyKey, code);
                if ("DB_ERROR".equals(code)) {
                    Throwable root = ex;
                    while (root.getCause() != null && root.getCause() != root) {
                        root = root.getCause();
                    }
                    // Diagnostic only: class and message with digit runs masked, so no identifier or amount is logged.
                    log.warn("T-14 DB_ERROR detail {}: {}", root.getClass().getSimpleName(),
                        String.valueOf(root.getMessage()).replaceAll("[0-9]{3,}", "#"));
                }
            }
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("applicationsProcessed", legacyLoans.size());
        result.put("appsCopied", appsCopied);
        result.put("loansMigrated", loansMigrated);
        result.put("loansSkippedExisting", loansSkippedExisting);
        result.put("loansQuarantined", loansQuarantined);
        result.put("installmentsGenerated", installments);
        result.put("chargesReplayed", charges);
        result.put("receiptsReplayed", receipts);
        result.put("loansForeclosed", foreclosed);
        result.put("loansClosed", closed);
        return result;
    }

    private Set<String> loadValidGroupStages() {
        return new HashSet<>(jdbc.queryForList(
            "SELECT code FROM sn_core.stage WHERE loan_type = 'GROUP' AND active = 1", String.class));
    }

    private Map<Long, Long> loadCentreBranchMap() {
        Map<Long, Long> map = new HashMap<>();
        for (Map<String, Object> row : jdbc.queryForList("SELECT id, branch_id FROM sn_group.centre")) {
            map.put(toLong(row.get("id")), toLong(row.get("branch_id")));
        }
        return map;
    }

    private static Map<String, Object> emptyCounts() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("applicationsProcessed", 0);
        result.put("appsCopied", 0);
        result.put("loansMigrated", 0);
        result.put("loansSkippedExisting", 0);
        result.put("loansQuarantined", 0);
        result.put("installmentsGenerated", 0);
        result.put("chargesReplayed", 0);
        result.put("receiptsReplayed", 0);
        result.put("loansForeclosed", 0);
        result.put("loansClosed", 0);
        return result;
    }
}
