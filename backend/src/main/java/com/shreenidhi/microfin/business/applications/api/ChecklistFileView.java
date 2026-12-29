package com.shreenidhi.microfin.business.applications.api;

import com.shreenidhi.microfin.business.applications.domain.DocCheckResult;
import java.time.LocalDateTime;

/** Active file matching a checklist requirement, with its latest check result (if any). */
public record ChecklistFileView(
    ApplicationFileSource fileSource,
    Long fileId,
    String fileType,
    String fileName,
    String contentType,
    long sizeBytes,
    LocalDateTime uploadedAt,
    DocCheckResult latestCheckResult,
    String latestCheckRemarks
) {
}
