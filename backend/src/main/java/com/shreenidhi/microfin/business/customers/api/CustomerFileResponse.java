package com.shreenidhi.microfin.business.customers.api;

import java.time.LocalDateTime;

/** Customer KYC file metadata returned by the API. */
public record CustomerFileResponse(
    Long id,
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
