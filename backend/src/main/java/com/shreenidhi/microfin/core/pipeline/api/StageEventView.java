package com.shreenidhi.microfin.core.pipeline.api;

import com.shreenidhi.microfin.core.pipeline.ApplicationStatus;
import com.shreenidhi.microfin.core.pipeline.StageEventKind;
import com.shreenidhi.microfin.core.pipeline.StageStatus;
import java.time.OffsetDateTime;

/** One historical stage transition returned by {@code GET /api/pipeline/applications/{id}/history}. */
public record StageEventView(
    int seq,
    StageEventKind kind,
    String fromStage,
    StageStatus fromStatus,
    String toStage,
    StageStatus toStatus,
    ApplicationStatus applicationStatus,
    OffsetDateTime at,
    Long byUserId,
    String byUserName,
    String remarks
) {
}
