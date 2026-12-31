package com.shreenidhi.microfin.common.migration;

import java.time.Instant;
import java.util.Map;

/**
 * Contract implemented by loan-type file migration services ({@code business.migration} and
 * {@code group.migration}) so {@link FileMigrationCoordinator} can orchestrate both without
 * introducing forbidden cross-module dependencies (ArchUnit).
 */
public interface FileMigrationModule {

    /** Loan type handled by this module: {@code BUSINESS} or {@code GROUP}. */
    String loanType();

    /** Copies legacy files for this loan type respecting mode, sample limit, and overall deadline. */
    FileMigrationStats migrateFiles(Long runId, String mode, int sampleLimit, Instant deadline);

    /** Aggregated counts produced by a single module run. */
    record FileMigrationStats(
        int legacyRowsSeen,
        int copied,
        int skippedExisting,
        int skippedFailed,
        int headChecked,
        int headBroken,
        long bytesCopied,
        Map<String, Integer> sourceTableCounts,
        Map<String, Integer> targetTableCounts
    ) {
    }
}
