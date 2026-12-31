package com.shreenidhi.microfin.group.collection.api;

import com.shreenidhi.microfin.core.identity.StaffReadService.StaffRef;
import com.shreenidhi.microfin.core.settings.api.LookupValueDto;
import com.shreenidhi.microfin.group.centres.domain.CentreStatus;
import com.shreenidhi.microfin.group.centres.domain.MeetingDay;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

/** Full centre collection sheet response with header totals and sorted member loan rows (T-53). */
public record CentreCollectionSheetResponse(
    LocalDate date,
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
    BigDecimal todayEmiDue,
    BigDecimal overdueEarlierDue,
    BigDecimal penaltyDue,
    BigDecimal chargesDue,
    BigDecimal totalDue,
    BigDecimal collectedToday,
    BigDecimal cashCollectedByMeToday,
    int openLoanCount,
    long loansDueCount,
    long loansCollectedTodayCount,
    long loansPendingCount,
    List<LookupValueDto> paymentModes,
    List<StaffRef> collectors,
    List<CentreCollectionLoanRow> rows
) {
}
