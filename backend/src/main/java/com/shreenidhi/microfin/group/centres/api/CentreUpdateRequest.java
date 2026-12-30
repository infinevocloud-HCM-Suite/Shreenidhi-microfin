package com.shreenidhi.microfin.group.centres.api;

import com.shreenidhi.microfin.group.centres.domain.MeetingDay;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalTime;

/** Request body to update editable fields of a group centre. */
public record CentreUpdateRequest(
    @NotBlank @Size(min = 2, max = 150) String name,
    @NotNull MeetingDay meetingDay,
    LocalTime meetingTime,
    @Size(max = 255) String meetingPlace,
    Integer minMembers,
    @NotNull Long version
) {
}
