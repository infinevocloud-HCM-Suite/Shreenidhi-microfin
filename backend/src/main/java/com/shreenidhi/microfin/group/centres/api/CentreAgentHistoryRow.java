package com.shreenidhi.microfin.group.centres.api;

import java.time.LocalDate;

/** Date-bounded agent assignment history row for a centre. */
public record CentreAgentHistoryRow(
    Long id,
    Long agentUserId,
    String agentName,
    LocalDate startDate,
    LocalDate endDate,
    String reason
) {
}
