package com.shreenidhi.microfin.business.applications.api;

import com.shreenidhi.microfin.core.products.api.RateBasis;
import com.shreenidhi.microfin.core.products.api.RepaymentFrequency;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** Request payload for {@code PUT /api/business/applications/{id}} after send-back to APPLY. */
public record BusinessApplicationUpdateRequest(
    @NotNull Long version,
    @NotNull Long productId,
    @NotNull @DecimalMin("1") BigDecimal requestedAmount,
    @NotNull @Min(1) Integer tenureMonths,
    RepaymentFrequency repaymentFrequency,
    BigDecimal interestRate,
    RateBasis rateBasis,
    @Size(max = 200) String loanPurpose,
    @Size(max = 500) String shopAddress,
    Boolean hasExistingLoan,
    BigDecimal existingLoanAmount,
    @Size(max = 150) String existingLoanProvider,
    LocalDate existingLoanEndDate,
    @DecimalMin("0") BigDecimal monthlyIncome,
    @Min(0) @Max(99) Integer yearsInBusiness,
    Boolean termsAccepted,
    @Size(max = 500) String remarks,
    @Valid List<GuarantorInput> guarantors
) {
}
