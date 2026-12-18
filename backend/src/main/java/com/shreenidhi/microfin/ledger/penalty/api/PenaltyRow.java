package com.shreenidhi.microfin.ledger.penalty.api;

import java.math.BigDecimal;
import java.time.LocalDate;

/** One penalty charge row in {@link PenaltyListResponse}. */
public record PenaltyRow(
    Long chargeId,
    Long installmentId,
    Integer instalmentSeq,
    LocalDate dueDate,
    String periodKey,
    LocalDate chargedOn,
    Long dpd,
    BigDecimal amount,
    BigDecimal paid,
    BigDecimal waived,
    BigDecimal balance,
    PenaltyFilter status,
    String statusLabel,
    String reason,
    boolean waivable,
    WaiverInfo waiver
) {
    /** Details of the waiver reversing this penalty, when waived. */
    public record WaiverInfo(
        Long waiverId,
        BigDecimal amount,
        String reason,
        Long approvedBy,
        String approvedByName,
        LocalDate waivedOn
    ) {
    }
}
