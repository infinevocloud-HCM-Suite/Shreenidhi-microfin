package com.shreenidhi.microfin.core.settings.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;

/** Payload for creating a holiday. */
public record CreateHolidayRequest(
    @NotNull LocalDate date,
    @NotBlank @Size(max = 100) String name,
    Long stateId
) {
}
