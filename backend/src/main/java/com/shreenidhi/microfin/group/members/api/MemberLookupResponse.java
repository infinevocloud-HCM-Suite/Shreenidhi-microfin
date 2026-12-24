package com.shreenidhi.microfin.group.members.api;

import java.util.List;

/** Response for {@code GET /api/group/members/lookup}. */
public record MemberLookupResponse(
    boolean found,
    List<MemberLookupMatch> matches
) {
}
