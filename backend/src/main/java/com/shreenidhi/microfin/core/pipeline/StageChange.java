package com.shreenidhi.microfin.core.pipeline;

/** Target state computed by {@link StageEngine} and applied by a loan module's {@link StageSubjectPort}. */
public record StageChange(
    String currentStage,
    StageStatus stageStatus,
    ApplicationStatus status,
    String rejectionReason
) {
}
