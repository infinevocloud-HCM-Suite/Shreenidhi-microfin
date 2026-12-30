package com.shreenidhi.microfin.group.applications.api;

import com.shreenidhi.microfin.core.products.api.RepaymentFrequency;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

/** Request payload to create a draft group member loan application at {@code APPLY}. */
public record GroupApplicationCreateRequest(
    @NotNull Long memberId,
    @NotNull Long productId,
    @NotNull @DecimalMin("0.01") BigDecimal requestedAmount,
    @NotNull @Min(1) Integer tenureMonths,
    @NotNull RepaymentFrequency repaymentFrequency,
    @DecimalMin("0.0001") BigDecimal interestRate,
    @Size(max = 200) String loanPurpose
) {
}
