package com.shreenidhi.microfin.group.applications.api;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;

/** Request payload for {@code POST /api/group/applications/{id}/disbursement}. */
public record GroupDisbursementRequest(
    @NotNull Long version,
    @NotNull @DecimalMin("0.01") BigDecimal disbursedAmount,
    @NotNull LocalDate disbursedOn,
    LocalDate firstDueDate,
    @NotBlank @Size(max = 30) String mode,
    @Size(max = 80) String reference,
    @Size(max = 500) String remarks
) {
}

