package com.shreenidhi.microfin.group.applications.api;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;

/** Request payload for {@code POST /api/group/applications/{id}/fee}. */
public record GroupFeeActionRequest(
    @NotNull Long version,
    @NotNull GroupFeeAction action,
    @DecimalMin("0.0000") @DecimalMax("100.0000") BigDecimal feePercent,
    @DecimalMin("0.00") BigDecimal otherFeeAmount,
    @DecimalMin("0.00") BigDecimal amountPaid,
    LocalDate paidOn,
    @Size(max = 30) String paymentMode,
    @Size(max = 50) String paymentReference,
    @Size(max = 500) String remarks
) {
}

