package com.shreenidhi.microfin.group.applications.api;

import com.shreenidhi.microfin.core.products.api.RepaymentFrequency;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

/** Request payload to create and start a group member loan application (spec §6). */
public record GroupApplicationCreateRequest(
    @NotNull Long memberId,
    @NotNull Long productId,
    @NotNull @DecimalMin("1") BigDecimal requestedAmount,
    @NotNull @Min(1) Integer tenureMonths,
    @NotNull RepaymentFrequency repaymentFrequency,
    @DecimalMin("0.0001") BigDecimal interestRate,
    @Size(max = 200) String loanPurpose
) {
}
