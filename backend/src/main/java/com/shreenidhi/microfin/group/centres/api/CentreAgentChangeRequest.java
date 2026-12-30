package com.shreenidhi.microfin.group.centres.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Request body to assign or change a centre's collection agent. */
public record CentreAgentChangeRequest(
    @NotNull Long agentUserId,
    @NotBlank @Size(min = 5, max = 200) String reason
) {
}
