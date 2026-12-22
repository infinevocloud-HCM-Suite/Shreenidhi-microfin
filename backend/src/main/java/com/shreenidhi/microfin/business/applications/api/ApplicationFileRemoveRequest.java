package com.shreenidhi.microfin.business.applications.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Request payload for {@code POST /api/business/applications/{id}/files/{fileId}/remove}. */
public record ApplicationFileRemoveRequest(
    @NotBlank @Size(min = 5, max = 200) String reason
) {
}
