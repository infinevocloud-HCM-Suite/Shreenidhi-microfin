package com.shreenidhi.microfin.business.customers.api;

import java.time.LocalDateTime;

/** Active customer KYC file summary exposed to {@code business.applications}. */
public record CustomerFileSummary(
    Long id,
    String fileType,
    String fileTypeLabel,
    String fileName,
    String contentType,
    long sizeBytes,
    LocalDateTime uploadedAt,
    String uploadedByName
) {
}
