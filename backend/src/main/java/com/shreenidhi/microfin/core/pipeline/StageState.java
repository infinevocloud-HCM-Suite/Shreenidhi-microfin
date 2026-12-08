package com.shreenidhi.microfin.core.pipeline;

/** Snapshot of an application's stage, scope ownership, and overall status read from a module port. */
public record StageState(
    String currentStage,
    StageStatus stageStatus,
    ApplicationStatus status,
    Long branchId,
    Long assignedUserId
) {
}
