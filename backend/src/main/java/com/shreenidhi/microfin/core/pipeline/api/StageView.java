package com.shreenidhi.microfin.core.pipeline.api;

import com.shreenidhi.microfin.core.pipeline.ApplicationStatus;
import com.shreenidhi.microfin.core.pipeline.StageStatus;

/** Current application stage summary returned by stage commands and endpoints. */
public record StageView(
    Long applicationId,
    String currentStage,
    StageStatus stageStatus,
    ApplicationStatus status
) {
}
