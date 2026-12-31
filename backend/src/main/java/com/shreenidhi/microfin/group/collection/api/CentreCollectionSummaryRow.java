package com.shreenidhi.microfin.group.collection.api;

import com.shreenidhi.microfin.group.centres.domain.CentreStatus;
import com.shreenidhi.microfin.group.centres.domain.MeetingDay;
import java.math.BigDecimal;
import java.time.LocalTime;

/** One centre row with today's collection totals on the Centre Collection selector list (T-53). */
public record CentreCollectionSummaryRow(
    Long centreId,
    String centreNumber,
    String centreName,
    Long branchId,
    String branchName,
    MeetingDay meetingDay,
    LocalTime meetingTime,
    String meetingPlace,
    CentreStatus status,
    Long currentAgentUserId,
    String currentAgentName,
    int activeMemberCount,
    int openLoanCount,
    int dueLoanCount,
    int collectedTodayCount,
    BigDecimal todayEmiDue,
    BigDecimal overdueEarlierDue,
    BigDecimal penaltyDue,
    BigDecimal totalDue,
    BigDecimal collectedToday
) {
}
