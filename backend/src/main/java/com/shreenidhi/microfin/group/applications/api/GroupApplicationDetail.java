package com.shreenidhi.microfin.group.applications.api;

import com.shreenidhi.microfin.core.pipeline.ApplicationStatus;
import com.shreenidhi.microfin.core.pipeline.StageStatus;
import com.shreenidhi.microfin.core.products.api.InterestMethod;
import com.shreenidhi.microfin.core.products.api.RateBasis;
import com.shreenidhi.microfin.core.products.api.RepaymentFrequency;
import com.shreenidhi.microfin.group.members.api.MemberSummary;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** Full detail view of a group member loan application. */
public record GroupApplicationDetail(
    Long id,
    String applicationNumber,
    MemberSummary member,
    String nomineeName,
    Long centreId,
    String centreNumber,
    String centreName,
    Long branchId,
    String branchName,
    Long productId,
    String productCode,
    String productName,
    BigDecimal requestedAmount,
    BigDecimal sanctionedAmount,
    BigDecimal interestRate,
    RateBasis rateBasis,
    InterestMethod interestMethod,
    RepaymentFrequency repaymentFrequency,
    Long rateOverriddenBy,
    Integer tenureMonths,
    String loanPurpose,
    String currentStage,
    StageStatus stageStatus,
    ApplicationStatus status,
    String rejectionReason,
    LocalDate appliedOn,
    Long version,
    LocalDateTime createdAt,
    Long createdBy,
    List<GroupDocumentView> documents,
    GroupTeleVerificationView teleVerification
) {
}
