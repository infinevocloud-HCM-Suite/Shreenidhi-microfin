package com.shreenidhi.microfin.group.collection.api;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

/** One loan payment line inside a bulk centre collection submission (T-53). */
public record CentreCollectionItemRequest(
    @NotNull Long loanId,
    @NotBlank @Pattern(regexp = "^[A-Za-z0-9-]{8,64}$") String requestId,
    @NotNull @DecimalMin("0.01") BigDecimal amount,
    @NotBlank String mode,
    @Size(max = 50) String reference,
    Boolean emiOnly
) {
}
