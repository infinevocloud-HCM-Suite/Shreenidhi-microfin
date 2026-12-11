package com.shreenidhi.microfin.ledger.schedule;

import java.time.LocalDate;

/** Abstraction over holiday lookups used by {@link ScheduleGenerator} to stay free of database access. */
@FunctionalInterface
public interface CollectionCalendar {

    boolean isHoliday(LocalDate date);
}
