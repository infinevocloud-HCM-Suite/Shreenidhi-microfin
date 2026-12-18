package com.shreenidhi.microfin.ledger.schedule;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** Deterministic output of {@link ScheduleGenerator#generate(ScheduleRequest)}. */
public record ScheduleResult(
    InterestResult interest,
    LocalDate startDate,
    LocalDate endDate,
    int instalmentCount,
    BigDecimal instalmentAmount,
    BigDecimal lastInstalmentAmount,
    List<ScheduleRow> rows
) {
    public ScheduleResult {
        rows = rows == null ? List.of() : List.copyOf(rows);
    }
}
