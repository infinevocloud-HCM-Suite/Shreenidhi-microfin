package com.shreenidhi.microfin.business.agents.api;

import com.shreenidhi.microfin.business.agents.domain.AssignmentEndReason;
import com.shreenidhi.microfin.business.agents.domain.AssignmentKind;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** Assignment history row ordered newest first. */
public record AssignmentHistoryRow(
    Long id,
    Long agentUserId,
    String agentName,
    AssignmentKind kind,
    LocalDate startDate,
    LocalDate endDate,
    LocalDate plannedEndDate,
    String revertToAgentName,
    String reason,
    String assignedByName,
    LocalDateTime assignedAt,
    String endedByName,
    LocalDateTime endedAt,
    AssignmentEndReason endReason
) {
}
