package com.shreenidhi.microfin.ledger.handover.api;

import com.shreenidhi.microfin.ledger.domain.HandoverStatus;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** One daily cash handover row returned by declaration, confirmation, and history endpoints. */
public record HandoverRow(
    Long id,
    LocalDate handoverDate,
    Long agentUserId,
    String agentName,
    Long branchId,
    String branchName,
    BigDecimal openingBalance,
    BigDecimal cashCollected,
    BigDecimal expected,
    BigDecimal declaredAmount,
    LocalDateTime declaredAt,
    BigDecimal cashHanded,
    BigDecimal shortfall,
    HandoverStatus status,
    Long receivedBy,
    String receivedByName,
    LocalDateTime receivedAt,
    String remarks,
    boolean lapsed
) {
}
