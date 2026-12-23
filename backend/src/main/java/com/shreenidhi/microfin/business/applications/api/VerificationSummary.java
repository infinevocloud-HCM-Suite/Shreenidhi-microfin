package com.shreenidhi.microfin.business.applications.api;

import com.shreenidhi.microfin.core.pipeline.StageStatus;
import java.util.List;

/** Combined verification state returned by {@code GET /api/business/applications/{id}/verification}. */
public record VerificationSummary(
    Long applicationId,
    String currentStage,
    StageStatus stageStatus,
    long version,
    long maxTeleAttempts,
    List<ChecklistItemView> checklist,
    List<DocumentRoundView> documentRounds,
    List<TeleAttemptView> teleAttempts,
    List<TeleSubjectView> teleSubjects
) {
}
