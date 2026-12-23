package com.shreenidhi.microfin.business.applications.api;

/** Request payload for {@code POST /api/business/applications/{id}/files/{fileId}/remove}. */
public record ApplicationFileRemoveRequest(
    String reason
) {
}
