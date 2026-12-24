package com.shreenidhi.microfin.reports.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** Full 4-sheet payload for {@code GET /api/reports/agent-efficiency} (T-26 rule 9). */
public record AgentEfficiencyResponse(
    LocalDate from,
    LocalDate to,
    List<AgentEfficiencyRow> rows,
    AgentEfficiencyRow total,
    List<DailyPoint> days,
    List<MissedRow> missed,
    List<ReceiptRow> receipts
) {

    /** Daily expected vs collected point credited to one agent. */
    public record DailyPoint(
        LocalDate date,
        Long agentUserId,
        String agentName,
        BigDecimal expected,
        BigDecimal collected
    ) {
    }

    /** Instalment due in [from, min(to, today - 1)] not fully paid on its due date. */
    public record MissedRow(
        String loanNumber,
        String borrowerName,
        Long agentUserId,
        String agentName,
        LocalDate dueDate,
        BigDecimal amount
    ) {
    }

    /** Receipt in [from, to] showing both credited holder and actual collector. */
    public record ReceiptRow(
        LocalDate receiptDate,
        String receiptNumber,
        String loanNumber,
        Long creditedAgentUserId,
        String creditedAgentName,
        Long collectedBy,
        String collectedByName,
        BigDecimal emiPart,
        BigDecimal penaltyPart
    ) {
    }
}
