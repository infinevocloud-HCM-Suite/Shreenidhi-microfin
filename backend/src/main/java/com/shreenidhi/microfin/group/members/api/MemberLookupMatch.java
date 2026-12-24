package com.shreenidhi.microfin.group.members.api;

/** Single hit inside {@link MemberLookupResponse}. */
public record MemberLookupMatch(
    boolean inScope,
    MemberSummary member,
    String memberNumber,
    String branchName
) {
}
