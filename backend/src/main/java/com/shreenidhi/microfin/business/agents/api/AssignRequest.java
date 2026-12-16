package com.shreenidhi.microfin.business.agents.api;

import com.shreenidhi.microfin.business.agents.domain.AssignmentKind;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;

/** Request body for assigning unassigned loans to an agent. */
public record AssignRequest(
    List<Long> loanIds,
    @NotNull Long agentUserId,
    @NotNull AssignmentKind kind,
    LocalDate plannedEndDate,
    @Size(max = 200) String reason
) {
}
