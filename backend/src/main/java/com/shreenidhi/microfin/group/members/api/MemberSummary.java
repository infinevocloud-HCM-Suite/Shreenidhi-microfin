package com.shreenidhi.microfin.group.members.api;

import com.shreenidhi.microfin.group.members.domain.MemberStatus;

/** Compact member summary returned by lookup and {@code MemberReadService}. */
public record MemberSummary(
    Long id,
    String memberNumber,
    String name,
    String phone,
    String aadhaarNumber,
    Long branchId,
    String branchName,
    MemberStatus status,
    long activeLoans,
    long totalLoans
) {
}

