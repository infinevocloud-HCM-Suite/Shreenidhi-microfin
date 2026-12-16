package com.shreenidhi.microfin.business.agents.api;

import jakarta.validation.constraints.Size;

/** Request body for ending a temporary cover early. */
public record EndCoverRequest(
    @Size(max = 200) String reason
) {
}
