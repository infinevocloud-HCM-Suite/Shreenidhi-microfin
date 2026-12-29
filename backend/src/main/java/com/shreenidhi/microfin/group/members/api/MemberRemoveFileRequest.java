package com.shreenidhi.microfin.group.members.api;

/** Request payload to soft-remove a member/nominee KYC file. */
public record MemberRemoveFileRequest(
    String reason
) {
}
