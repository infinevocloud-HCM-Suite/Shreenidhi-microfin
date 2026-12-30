package com.shreenidhi.microfin.group.centres.api;

import com.shreenidhi.microfin.group.centres.domain.CentreStatus;
import com.shreenidhi.microfin.group.centres.domain.MeetingDay;
import java.time.LocalTime;

/** Summary row for the Centres list endpoint. */
public record CentreListRow(
    Long id,
    String centreNumber,
    String name,
    Long branchId,
    String branchName,
    MeetingDay meetingDay,
    LocalTime meetingTime,
    String meetingPlace,
    int minMembers,
    int maxMembers,
    int activeMemberCount,
    Long currentAgentUserId,
    String currentAgentName,
    CentreStatus status,
    long version
) {
}
