package com.shreenidhi.microfin.business.migration;

import com.shreenidhi.microfin.business.migration.BusinessFileCopySupport.BusinessFileTask;
import com.shreenidhi.microfin.common.migration.FileMigrationModule;
import com.shreenidhi.microfin.common.migration.MigrationFileSupport;
import com.shreenidhi.microfin.common.migration.MigrationFileSupport.BatchExecutionResult;
import com.shreenidhi.microfin.common.migration.MigrationFileSupport.FileWorkSpec;
import java.time.Instant;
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

/**
 * Business-loan legacy file copier ({@code sn_legacy.loan_files}, {@code shop_verification_files},
 * {@code disbursement_files}) implementing T-29 Part B rules 11–18 with 4 threads and rollback cleanup.
 */
@Slf4j
@Service
@Profile("migration")
@RequiredArgsConstructor
public class BusinessFileMigrationService implements FileMigrationModule {

    private final JdbcTemplate jdbc;
    private final MigrationFileSupport fileSupport;
    private final BusinessFileCopySupport copySupport;

    @Override
    public String loanType() {
        return "BUSINESS";
    }

    @Override
    public FileMigrationStats migrateFiles(Long runId, String mode, int sampleLimit, Instant deadline) {
        Set<String> existingCust = new HashSet<>(jdbc.queryForList(
            "SELECT migrated_from FROM sn_business.customer_file WHERE migrated_from IS NOT NULL", String.class));
        Set<String> existingApp = new HashSet<>(jdbc.queryForList(
            "SELECT migrated_from FROM sn_business.application_file WHERE migrated_from IS NOT NULL", String.class));

        Map<String, Integer> sourceTableCounts = new LinkedHashMap<>();
        Map<String, Integer> existingCounter = new HashMap<>();
        List<BusinessFileTask> tasks = copySupport.loadAllTasks(
            runId, existingCust, existingApp, sourceTableCounts, existingCounter);

        int skippedExisting = existingCounter.getOrDefault("skipped", 0);
        int preFailed = existingCounter.getOrDefault("preFailed", 0);
        int legacyRowsSeen = sourceTableCounts.values().stream().mapToInt(Integer::intValue).sum();

        BatchExecutionResult batch = fileSupport.executeFileBatch(
            runId,
            "BUSINESS",
            mode,
            sampleLimit,
            deadline,
            tasks,
            t -> new FileWorkSpec(t.codedKey(), t.category(), t.rawUrl(), t.rawFileName()),
            (t, res) -> copySupport.insertTargetRow(
                t, res.stored(), res.sanitizedFileName(), res.originalSizeBytes())
        );

        // Rule 13 on every run: a run stopped between the inserts and this step must still settle active/removed.
        copySupport.enforceCustomerNewestActive();

        int totalFailed = preFailed + batch.skippedFailed();
        Map<String, Integer> targetCounts = copySupport.queryTargetCounts();
        log.info("T-29 BUSINESS file copy finished: copied={} skippedExisting={} skippedFailed={} headChecked={} headBroken={}",
            batch.copied(), skippedExisting, totalFailed, batch.headChecked(), batch.headBroken());
        return new FileMigrationStats(
            legacyRowsSeen,
            batch.copied(),
            skippedExisting,
            totalFailed,
            batch.headChecked(),
            batch.headBroken(),
            batch.bytesCopied(),
            sourceTableCounts,
            targetCounts
        );
    }
}
