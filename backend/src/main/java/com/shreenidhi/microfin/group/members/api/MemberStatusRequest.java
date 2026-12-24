package com.shreenidhi.microfin.group.members.api;

import com.shreenidhi.microfin.group.members.domain.MemberStatus;
import jakarta.validation.constraints.NotNull;

/** Request payload to change member status. */
public record MemberStatusRequest(
    @NotNull Long version,
    @NotNull MemberStatus status,
    String reason
) {
}
