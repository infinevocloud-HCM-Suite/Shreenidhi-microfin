package com.shreenidhi.microfin.ledger.schedule.api;

import com.shreenidhi.microfin.ledger.domain.RateBasis;
import com.shreenidhi.microfin.ledger.domain.RepaymentFrequency;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.LocalDate;

/** Request payload for {@code POST /api/loans/quote}; actor and loan type come from {@code CurrentUser}. */
public record QuoteRequestDto(
    @NotNull Long productId,
    @NotNull BigDecimal amount,
    @NotNull Integer tenureMonths,
    RepaymentFrequency frequency,
    BigDecimal interestRate,
    RateBasis rateBasis,
    LocalDate disbursedOn,
    LocalDate firstDueDate,
    Long stateId,
    Boolean includeRows
) {
}
