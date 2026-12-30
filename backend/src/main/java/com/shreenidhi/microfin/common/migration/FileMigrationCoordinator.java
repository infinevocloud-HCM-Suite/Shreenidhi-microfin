package com.shreenidhi.microfin.common.migration;

import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.safeErrorCode;

import com.shreenidhi.microfin.common.migration.FileMigrationModule.FileMigrationStats;
import com.shreenidhi.microfin.common.security.JobActor;
import com.shreenidhi.microfin.common.security.SystemUser;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

/**
 * Coordinates T-29 Part B ({@code 06-files}) across {@link FileMigrationModule} implementations
 * ({@code BUSINESS} and {@code GROUP}) under one {@code migration_run} record.
 */
@Slf4j
@Service
@Profile("migration")
@RequiredArgsConstructor
public class FileMigrationCoordinator {

    public static final String STEP_NAME = "06-files";

    private final MigrationFileProperties props;
    private final MigrationJdbcSupport support;
    private final MigrationFileSupport fileSupport;
    private final List<FileMigrationModule> modules;

    /** Runs configured modules using defaults from {@link MigrationFileProperties}. */
    public Map<String, Object> migrateFiles() {
        return migrateFiles(props.getMode(), props.getLoanType(), props.getSampleLimit());
    }

    /** Runs {@code 06-files} for {@code loanType} ({@code all|business|group}) and {@code mode} ({@code full|trial}). */
    public Map<String, Object> migrateFiles(String rawMode, String rawLoanType, int sampleLimit) {
        String mode = "trial".equalsIgnoreCase(rawMode) ? "TRIAL" : "FULL";
        String loanType = rawLoanType == null ? "ALL" : rawLoanType.trim().toUpperCase(Locale.ROOT);
        int effectiveSample = sampleLimit > 0 ? sampleLimit : 50;
        Instant deadline = fileSupport.nowInstant().plus(Duration.ofMinutes(Math.max(1, props.getMaxRunMinutes())));

        Long runId = support.startRun(STEP_NAME, mode);
        JobActor.set(SystemUser.ID);
        try {
            Map<String, Object> counts = new LinkedHashMap<>();
            counts.put("loanType", loanType);
            counts.put("sampleLimit", "TRIAL".equals(mode) ? effectiveSample : null);

            int totalLegacy = 0;
            int totalCopied = 0;
            int totalExisting = 0;
            int totalFailed = 0;
            int totalHeadChecked = 0;
            int totalHeadBroken = 0;
            long totalBytes = 0L;
            Map<String, Integer> sourceCounts = new LinkedHashMap<>();
            Map<String, Integer> targetCounts = new LinkedHashMap<>();

            List<FileMigrationModule> ordered = modules.stream()
                .sorted(Comparator.comparing(FileMigrationModule::loanType))
                .toList();

            for (FileMigrationModule mod : ordered) {
                if (!matchesScope(loanType, mod.loanType())) {
                    continue;
                }
                FileMigrationStats stats = mod.migrateFiles(runId, mode, effectiveSample, deadline);
                totalLegacy += stats.legacyRowsSeen();
                totalCopied += stats.copied();
                totalExisting += stats.skippedExisting();
                totalFailed += stats.skippedFailed();
                totalHeadChecked += stats.headChecked();
                totalHeadBroken += stats.headBroken();
                totalBytes += stats.bytesCopied();
                sourceCounts.putAll(stats.sourceTableCounts());
                targetCounts.putAll(stats.targetTableCounts());
            }

            counts.put("legacyRowsSeen", totalLegacy);
            counts.put("filesCopied", totalCopied);
            counts.put("filesSkippedExisting", totalExisting);
            counts.put("filesSkippedFailed", totalFailed);
            counts.put("headChecked", totalHeadChecked);
            counts.put("headBroken", totalHeadBroken);
            counts.put("totalBytesCopied", totalBytes);
            counts.put("sourceTables", sourceCounts);
            counts.put("targetTables", targetCounts);

            support.finishRun(runId, "SUCCESS", counts, null);
            log.info("T-29 file migration finished: {}", counts);
            return counts;
        } catch (RuntimeException ex) {
            String code = safeErrorCode(ex);
            support.finishRun(runId, "FAILED", null, code);
            log.error("T-29 file migration failed: {}", code);
            throw ex;
        } finally {
            JobActor.clear();
        }
    }

    private static boolean matchesScope(String scope, String moduleLoanType) {
        return "ALL".equals(scope) || scope.equalsIgnoreCase(moduleLoanType);
    }
}
