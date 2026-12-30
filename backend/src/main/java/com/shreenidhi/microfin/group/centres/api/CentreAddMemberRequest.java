package com.shreenidhi.microfin.group.centres.api;

import jakarta.validation.constraints.NotNull;

/** Request body to add an active member to a centre. */
public record CentreAddMemberRequest(@NotNull Long memberId) {
}
