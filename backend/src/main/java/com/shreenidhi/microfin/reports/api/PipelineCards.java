package com.shreenidhi.microfin.reports.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** Pipeline snapshot (pending by stage) and period flow cards for the Home dashboard (T-22 rule 8). */
public record PipelineCards(
    LocalDate from,
    LocalDate to,
    boolean scopeEmpty,
    List<StageCount> pendingByStage,
    long submitted,
    long disbursedCount,
    BigDecimal disbursedAmount,
    long rejected
) {
    public record StageCount(String stageCode, String stageName, long count) {
    }
}

