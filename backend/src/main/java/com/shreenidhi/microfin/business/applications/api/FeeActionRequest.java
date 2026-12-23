package com.shreenidhi.microfin.business.applications.api;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;

/** Request payload for {@code POST /api/business/applications/{id}/fee}. */
public record FeeActionRequest(
    @NotNull Long version,
    @NotNull FeeAction action,
    @DecimalMin("0.0000") @DecimalMax("100.0000") BigDecimal feePercent,
    @DecimalMin("0.00") BigDecimal amountPaid,
    LocalDate paidOn,
    @Size(max = 30) String paymentMode,
    @Size(max = 80) String paymentReference,
    @Size(max = 500) String remarks
) {
}
