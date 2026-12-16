package com.shreenidhi.microfin.business.agents.api;

import com.shreenidhi.microfin.business.agents.domain.AssignmentKind;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;

/** Request body for moving assigned loans (by loan id list or all loans of an agent in scope) to another agent. */
public record MoveRequest(
    List<Long> loanIds,
    Long fromAgentUserId,
    @NotNull Long toAgentUserId,
    @NotNull AssignmentKind kind,
    LocalDate plannedEndDate,
    @Size(max = 200) String reason
) {
}
