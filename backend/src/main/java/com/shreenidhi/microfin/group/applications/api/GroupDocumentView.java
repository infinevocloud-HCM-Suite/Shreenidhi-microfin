package com.shreenidhi.microfin.group.applications.api;

import com.shreenidhi.microfin.group.applications.domain.GroupDocStatus;
import com.shreenidhi.microfin.group.members.domain.MemberFileAppliesTo;
import java.time.LocalDateTime;

/** Document verification row combining {@code sn_group.member_file} metadata and {@code sn_group.loan_document} status. */
public record GroupDocumentView(
    Long id,
    Long memberFileId,
    MemberFileAppliesTo appliesTo,
    String fileType,
    String fileName,
    String contentType,
    Long sizeBytes,
    boolean active,
    GroupDocStatus verificationStatus,
    Long verifiedBy,
    String verifiedByName,
    LocalDateTime verifiedAt,
    String remarks,
    boolean viewedByMe
) {
}
