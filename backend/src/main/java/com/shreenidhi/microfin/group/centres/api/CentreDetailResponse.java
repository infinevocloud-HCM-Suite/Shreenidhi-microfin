package com.shreenidhi.microfin.group.centres.api;

import com.shreenidhi.microfin.group.centres.domain.CentreStatus;
import com.shreenidhi.microfin.group.centres.domain.MeetingDay;
import java.time.LocalTime;
import java.util.List;

/** Full centre detail response combining centre info, active members, agent history, and size requests. */
public record CentreDetailResponse(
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
    long version,
    List<CentreMemberRow> members,
    List<CentreAgentHistoryRow> agentHistory,
    List<CentreSizeRequestRow> sizeRequests
) {
}
