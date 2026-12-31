package com.shreenidhi.microfin.group.applications.api;

import com.shreenidhi.microfin.core.pipeline.ApplicationStatus;
import com.shreenidhi.microfin.core.pipeline.StageStatus;
import com.shreenidhi.microfin.core.products.api.RepaymentFrequency;
import java.math.BigDecimal;
import java.time.LocalDate;

/** Summary row returned by {@code GET /api/group/applications}. */
public record GroupApplicationListRow(
    Long id,
    String applicationNumber,
    Long memberId,
    String memberNumber,
    String memberName,
    Long centreId,
    String centreNumber,
    String centreName,
    Long branchId,
    String branchName,
    Long productId,
    String productName,
    BigDecimal requestedAmount,
    BigDecimal sanctionedAmount,
    Integer tenureMonths,
    RepaymentFrequency repaymentFrequency,
    String currentStage,
    StageStatus stageStatus,
    ApplicationStatus status,
    LocalDate appliedOn
) {
}
