package com.shreenidhi.microfin.business.agents.api;

import com.shreenidhi.microfin.business.agents.domain.AssignmentKind;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;

/** Request body for assigning unassigned loans to an agent. */
public record AssignRequest(
    List<Long> loanIds,
    Long agentUserId,
    AssignmentKind kind,
    LocalDate plannedEndDate,
    @Size(max = 200) String reason
) {
}
