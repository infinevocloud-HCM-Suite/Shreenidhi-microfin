package com.shreenidhi.microfin.group.members.api;

import java.util.List;

/** Full member profile response combining member, optional nominee, active files, and group loans. */
public record MemberProfileResponse(
    MemberResponse member,
    List<MemberFileResponse> files,
    List<MemberLoanRow> loans
) {
}
