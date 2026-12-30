package com.shreenidhi.microfin.group.applications.api;

import com.shreenidhi.microfin.group.applications.domain.GroupDocAction;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/** Request payload for {@code POST /api/group/applications/{id}/documents/verify}. */
public record GroupDocumentVerifyRequest(
    @NotNull GroupDocAction action,
    @Valid List<GroupDocumentCheckInput> checks,
    @Size(max = 500) String remarks
) {
}
