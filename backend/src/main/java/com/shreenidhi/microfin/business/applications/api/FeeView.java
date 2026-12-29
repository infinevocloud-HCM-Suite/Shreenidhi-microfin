package com.shreenidhi.microfin.business.applications.api;

import com.shreenidhi.microfin.business.applications.domain.ProcessingFeeStatus;
import java.math.BigDecimal;
import java.time.LocalDate;

/** Processing fee preview and settlement view for a business loan application. */
public record FeeView(
    Long applicationId,
    Long version,
    BigDecimal sanctionedAmount,
    BigDecimal defaultFeePercent,
    BigDecimal feePercent,
    Long feePercentOverriddenBy,
    BigDecimal feeAmount,
    BigDecimal gstPercent,
    BigDecimal gstAmount,
    BigDecimal totalDue,
    int backdateLimitDays,
    ProcessingFeeStatus status,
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
