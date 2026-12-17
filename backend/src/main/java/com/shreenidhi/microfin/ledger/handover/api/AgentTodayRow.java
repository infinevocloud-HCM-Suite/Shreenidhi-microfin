package com.shreenidhi.microfin.ledger.handover.api;

import java.math.BigDecimal;

/** One agent row in {@code GET /api/cash-handovers/today?branchId=}. */
public record AgentTodayRow(
    Long agentUserId,
    String agentName,
    BigDecimal openingBalance,
    BigDecimal cashCollected,
    BigDecimal expected,
    BigDecimal totalCashInHand,
    BigDecimal limit,
    boolean overLimit,
    HandoverRow handover,
    boolean canConfirm
) {
}
