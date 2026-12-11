package com.shreenidhi.microfin.ledger.schedule;

import com.shreenidhi.microfin.ledger.domain.InterestMethod;
import com.shreenidhi.microfin.ledger.domain.RateBasis;
import com.shreenidhi.microfin.ledger.domain.RepaymentFrequency;
import java.math.BigDecimal;
import java.time.LocalDate;

/** Pure input command for {@link ScheduleGenerator#generate(ScheduleRequest)}. */
public record ScheduleRequest(
    BigDecimal principal,
    BigDecimal interestRate,
    RateBasis rateBasis,
    InterestMethod interestMethod,
    int tenureMonths,
    RepaymentFrequency frequency,
    LocalDate disbursedOn,
    LocalDate firstDueDate,
    boolean skipSundays,
    boolean skipHolidays,
    CollectionCalendar calendar
) {
}
