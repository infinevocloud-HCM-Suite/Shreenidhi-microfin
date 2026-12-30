package com.shreenidhi.microfin.group.centres.api;

import com.shreenidhi.microfin.group.centres.domain.SizeRequestStatus;
import java.time.LocalDateTime;

/** Centre size-increase request row. */
public record CentreSizeRequestRow(
    Long id,
    Long centreId,
    String centreNumber,
    String centreName,
    Long branchId,
    String branchName,
    int currentSize,
    int requestedSize,
    String reason,
    SizeRequestStatus status,
    Long requestedBy,
    String requestedByName,
    LocalDateTime requestedAt,
    Long decidedBy,
    String decidedByName,
    LocalDateTime decidedAt,
    String decisionRemarks
) {
}
