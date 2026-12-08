package com.shreenidhi.microfin.core.pipeline;

import com.shreenidhi.microfin.common.LoanType;

/** Spring application event published inside the stage transaction whenever a stage command succeeds (A4). */
public record StageMoved(
    LoanType loanType,
    Long applicationId,
    Long eventId,
    StageEventKind kind,
    String fromStage,
    StageStatus fromStatus,
    ApplicationStatus fromApplicationStatus,
    String toStage,
    StageStatus toStatus,
    ApplicationStatus applicationStatus
) {
}
