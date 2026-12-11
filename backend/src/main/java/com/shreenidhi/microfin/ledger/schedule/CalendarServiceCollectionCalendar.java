package com.shreenidhi.microfin.ledger.schedule;

import com.shreenidhi.microfin.core.settings.CalendarService;
import java.time.LocalDate;
import java.util.Objects;

/** {@link CollectionCalendar} backed by {@link CalendarService#isHoliday(LocalDate, Long)}. */
public final class CalendarServiceCollectionCalendar implements CollectionCalendar {

    private final CalendarService calendarService;
    private final Long stateId;

    public CalendarServiceCollectionCalendar(CalendarService calendarService, Long stateId) {
        this.calendarService = Objects.requireNonNull(calendarService, "calendarService must not be null");
        this.stateId = stateId;
    }

    @Override
    public boolean isHoliday(LocalDate date) {
        return calendarService.isHoliday(date, stateId);
    }
}
