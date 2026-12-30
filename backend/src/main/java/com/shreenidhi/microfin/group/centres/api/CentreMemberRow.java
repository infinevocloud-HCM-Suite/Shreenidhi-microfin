package com.shreenidhi.microfin.group.centres.api;

import com.shreenidhi.microfin.group.members.domain.MemberStatus;
import java.time.LocalDate;

/** Active member row inside a centre detail response. */
public record CentreMemberRow(
    Long centreMemberId,
    Long memberId,
    String memberNumber,
    String fullName,
    String phone,
    MemberStatus memberStatus,
    boolean leader,
    LocalDate joinedOn
) {
}
