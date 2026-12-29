package com.shreenidhi.microfin.group.members.api;

import com.shreenidhi.microfin.group.members.domain.MemberFileAppliesTo;
import java.time.LocalDateTime;

/** Member or nominee KYC file response. */
public record MemberFileResponse(
    Long id,
    MemberFileAppliesTo appliesTo,
    String fileType,
    String fileTypeLabel,
    Long nomineeId,
    String fileName,
    String contentType,
    Long sizeBytes,
    LocalDateTime uploadedAt,
    String uploadedByName,
    boolean active,
    LocalDateTime removedAt,
    String removeReason
) {
}
