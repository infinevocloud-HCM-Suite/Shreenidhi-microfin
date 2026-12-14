package com.shreenidhi.microfin.ledger.posting.api;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;

/** HTTP payload for {@code POST /api/loans/{loanId}/receipts}. */
public record ReceiptRequestDto(
    @NotBlank @Pattern(regexp = "^[A-Za-z0-9-]{8,64}$") String requestId,
    @NotNull @DecimalMin("0.01") BigDecimal amount,
    @NotBlank String mode,
    @Size(max = 50) String reference,
    Boolean emiOnly,
    LocalDate receiptDate,
    @Size(max = 200) String reason,
    Long collectedBy,
    BigDecimal latitude,
    BigDecimal longitude
) {
}
