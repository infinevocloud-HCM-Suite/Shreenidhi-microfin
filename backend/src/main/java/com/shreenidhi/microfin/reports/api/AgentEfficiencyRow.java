package com.shreenidhi.microfin.reports.api;

import java.math.BigDecimal;

/** Per-agent (or Unassigned) efficiency summary row (T-26 rule 9). */
public record AgentEfficiencyRow(
    Long agentUserId,
    String agentName,
    int loans,
    BigDecimal expected,
    BigDecimal collected,
    BigDecimal efficiencyPercent,
    BigDecimal advance,
    BigDecimal penaltyCollected,
    int missedCount,
    BigDecimal missedAmount,
    BigDecimal overdue,
    BigDecimal collectedForOthers
) {
}
