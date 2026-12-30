package com.shreenidhi.microfin.group.applications.api;

import com.shreenidhi.microfin.group.applications.domain.GroupFeeStatus;
import java.math.BigDecimal;
import java.time.LocalDate;

/** Processing fee preview and settlement view for a group loan application. */
public record GroupFeeView(
    Long applicationId,
    Long version,
    BigDecimal sanctionedAmount,
    BigDecimal defaultFeePercent,
    BigDecimal feePercent,
    Long feePercentOverriddenBy,
    BigDecimal feeAmount,
    BigDecimal gstPercent,
    BigDecimal gstAmount,
    BigDecimal otherFeeAmount,
    BigDecimal totalDue,
    int backdateLimitDays,
    GroupFeeStatus status,
    BigDecimal amountPaid,
    LocalDate paidOn,
    String paymentMode,
    String paymentReference,
    Long collectedBy,
    String remarks,
    Long chargeId,
    Long receiptId
) {
}

