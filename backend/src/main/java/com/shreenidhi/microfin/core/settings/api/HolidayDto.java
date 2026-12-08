package com.shreenidhi.microfin.core.settings.api;

import java.time.LocalDate;

/** Non-collection holiday DTO. */
public record HolidayDto(
    Long id,
    LocalDate date,
    String name,
    Long stateId,
    String stateName
) {
}
