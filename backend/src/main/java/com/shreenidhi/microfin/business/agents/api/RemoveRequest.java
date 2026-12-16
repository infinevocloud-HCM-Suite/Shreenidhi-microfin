package com.shreenidhi.microfin.business.agents.api;

import jakarta.validation.constraints.Size;
import java.util.List;

/** Request body for returning assigned loans to the unassigned pool. */
public record RemoveRequest(
    List<Long> loanIds,
    @Size(max = 200) String reason
) {
}
