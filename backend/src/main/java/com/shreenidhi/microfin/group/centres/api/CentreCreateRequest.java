package com.shreenidhi.microfin.group.centres.api;

import com.shreenidhi.microfin.group.centres.domain.MeetingDay;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalTime;

/** Request body to create a new group centre. */
public record CentreCreateRequest(
    @NotNull Long branchId,
    @NotBlank @Size(min = 2, max = 150) String name,
    @NotNull MeetingDay meetingDay,
    LocalTime meetingTime,
    @Size(max = 255) String meetingPlace,
    @NotNull Long agentUserId,
    Integer minMembers,
    Integer maxMembers
) {
}
