package com.shreenidhi.microfin.group.members.api;

import com.shreenidhi.microfin.group.members.domain.MemberStatus;

/** Summary row for the Members list page. */
public record MemberListRow(
    Long id,
    String memberNumber,
    String name,
    String phone,
    String aadhaarNumber,
    String branchName,
    MemberStatus status,
    boolean needsReview,
    long activeLoans
) {
}

