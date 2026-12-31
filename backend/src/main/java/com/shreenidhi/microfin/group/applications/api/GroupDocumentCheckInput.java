package com.shreenidhi.microfin.group.applications.api;

import com.shreenidhi.microfin.group.applications.domain.GroupDocStatus;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Per-document verification decision submitted at the group {@code DOCUMENTS} stage. */
public record GroupDocumentCheckInput(
    @NotNull Long memberFileId,
    @NotNull GroupDocStatus status,
    @Size(max = 300) String remarks
) {
}
