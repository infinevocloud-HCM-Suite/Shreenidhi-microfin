package com.shreenidhi.microfin.business.applications.api;

import com.shreenidhi.microfin.core.pipeline.ApplicationStatus;
import com.shreenidhi.microfin.core.pipeline.StageStatus;
import java.math.BigDecimal;
import java.time.LocalDate;

/** Summary row returned by {@code GET /api/business/applications}. */
public record BusinessApplicationListRow(
    Long id,
    String applicationNumber,
    Long customerId,
    String customerName,
    Long branchId,
    String branchName,
    Long productId,
    String productName,
    BigDecimal requestedAmount,
    Integer tenureMonths,
    String currentStage,
    StageStatus stageStatus,
    ApplicationStatus status,
    LocalDate appliedOn,
    Long createdBy,
    String createdByName
) {
}
