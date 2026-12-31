package com.shreenidhi.microfin.group.applications.api;

import com.shreenidhi.microfin.group.applications.domain.GroupTeleAction;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Request payload for {@code POST /api/group/applications/{id}/tele-verification}. */
public record GroupTeleVerificationRequest(
    @NotNull GroupTeleAction action,
    @Valid GroupTeleAttemptInput attempt,
    String toStage,
    @Size(max = 500) String remarks
) {
}
