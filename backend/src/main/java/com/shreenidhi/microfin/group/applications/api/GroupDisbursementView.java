package com.shreenidhi.microfin.group.applications.api;

import com.shreenidhi.microfin.core.products.api.RepaymentFrequency;
import com.shreenidhi.microfin.group.centres.domain.MeetingDay;
import java.math.BigDecimal;
import java.time.LocalDate;

/** Disbursement preview and persisted state for a group member loan application. */
public record GroupDisbursementView(
    Long applicationId,
    Long version,
    BigDecimal sanctionedAmount,
    int backdateLimitDays,
    Long centreId,
    String centreName,
    MeetingDay centreMeetingDay,
    Long centreAgentUserId,
    String centreAgentName,
    RepaymentFrequency repaymentFrequency,
    LocalDate defaultFirstDueDate,
    boolean disbursed,
    Long loanId,
    String loanNumber,
    BigDecimal disbursedAmount,
    LocalDate disbursedOn,
    LocalDate firstDueDate,
    String mode,
    String reference,
    String remarks,
    Long disbursedBy
) {
}

