package com.shreenidhi.microfin.business.applications.api;

import com.shreenidhi.microfin.core.products.api.DocumentAppliesTo;
import java.time.LocalDateTime;

/** Application file metadata returned by file upload/remove and detail endpoints. */
public record ApplicationFileView(
    Long id,
    ApplicationFileSource source,
    Long guarantorId,
    DocumentAppliesTo appliesTo,
    String fileType,
    String fileTypeLabel,
    String fileName,
    String contentType,
    long sizeBytes,
    LocalDateTime uploadedAt,
    String uploadedByName,
    boolean active,
    LocalDateTime removedAt,
    String removeReason
) {
}
