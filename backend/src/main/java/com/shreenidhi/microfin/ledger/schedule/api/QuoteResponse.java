package com.shreenidhi.microfin.ledger.schedule.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.shreenidhi.microfin.ledger.domain.InterestMethod;
import com.shreenidhi.microfin.ledger.domain.RateBasis;
import com.shreenidhi.microfin.ledger.domain.RepaymentFrequency;
import com.shreenidhi.microfin.ledger.schedule.ScheduleRow;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** Calculated loan quote returned by {@code POST /api/loans/quote}. */
public record QuoteResponse(
    Long productId,
    String productCode,
    BigDecimal principal,
    BigDecimal interestRate,
    RateBasis rateBasis,
    RateSource rateSource,
    InterestMethod interestMethod,
    int tenureMonths,
    RepaymentFrequency frequency,
    LocalDate disbursedOn,
    LocalDate startDate,
    LocalDate endDate,
    BigDecimal totalInterest,
    BigDecimal totalReceivable,
    int instalmentCount,
    BigDecimal instalmentAmount,
    BigDecimal lastInstalmentAmount,
    LocalDate firstDueDate,
    LocalDate lastDueDate,
    @JsonInclude(JsonInclude.Include.NON_NULL) List<ScheduleRow> rows
) {
}
