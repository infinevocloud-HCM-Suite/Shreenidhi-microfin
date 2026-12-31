package com.shreenidhi.microfin.group.migration;

import com.shreenidhi.microfin.common.migration.FileMigrationModule;
import com.shreenidhi.microfin.common.migration.MigrationFileSupport;
import com.shreenidhi.microfin.common.migration.MigrationFileSupport.BatchExecutionResult;
import com.shreenidhi.microfin.common.migration.MigrationFileSupport.FileWorkSpec;
import com.shreenidhi.microfin.group.migration.GroupFileCopySupport.GroupFileTask;
import com.shreenidhi.microfin.group.migration.GroupFileCopySupport.LoanDocResult;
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
 * Group-loan legacy file copier ({@code sn_legacy.member_files}, {@code nominee_files} →
 * {@code sn_group.member_file}, then {@code loan_documents} → {@code sn_group.loan_document})
 * implementing T-29 Part B rules 11–18 with 4 threads and rollback cleanup.
 */
@Slf4j
@Service
@Profile("migration")
@RequiredArgsConstructor
public class GroupFileMigrationService implements FileMigrationModule {

    private final JdbcTemplate jdbc;
    private final MigrationFileSupport fileSupport;
    private final GroupFileCopySupport copySupport;

    @Override
    public String loanType() {
        return "GROUP";
    }

    @Override
    public FileMigrationStats migrateFiles(Long runId, String mode, int sampleLimit, Instant deadline) {
        Set<String> existingMemberFiles = new HashSet<>(jdbc.queryForList(
            "SELECT migrated_from FROM sn_group.member_file WHERE migrated_from IS NOT NULL", String.class));

        Map<String, Integer> sourceTableCounts = new LinkedHashMap<>();
        Map<String, Integer> existingCounter = new HashMap<>();
        List<GroupFileTask> tasks = copySupport.loadAllTasks(
            runId, existingMemberFiles, sourceTableCounts, existingCounter);

        int skippedExisting = existingCounter.getOrDefault("skipped", 0);
        int preFailed = existingCounter.getOrDefault("preFailed", 0);

        BatchExecutionResult batch = fileSupport.executeFileBatch(
            runId,
            "GROUP",
            mode,
            sampleLimit,
            deadline,
            tasks,
            t -> new FileWorkSpec(t.codedKey(), t.category(), t.rawUrl(), t.rawFileName()),
            (t, res) -> copySupport.insertMemberFile(
                t, res.stored(), res.sanitizedFileName(), res.originalSizeBytes())
        );

        LoanDocResult docResult = copySupport.linkLoanDocuments(runId, sourceTableCounts);
        int legacyRowsSeen = sourceTableCounts.values().stream().mapToInt(Integer::intValue).sum();
        int totalFailed = preFailed + batch.skippedFailed() + docResult.unmatched();
        Map<String, Integer> targetCounts = copySupport.queryTargetCounts();

        log.info("T-29 GROUP file copy finished: copied={} docsLinked={} docsUnmatched={} skippedExisting={} skippedFailed={} headChecked={} headBroken={}",
            batch.copied(), docResult.linked(), docResult.unmatched(), skippedExisting + docResult.existing(),
            totalFailed, batch.headChecked(), batch.headBroken());

        return new FileMigrationStats(
            legacyRowsSeen,
            batch.copied() + docResult.linked(),
            skippedExisting + docResult.existing(),
            totalFailed,
            batch.headChecked(),
            batch.headBroken(),
            batch.bytesCopied(),
            sourceTableCounts,
            targetCounts
        );
    }
}
