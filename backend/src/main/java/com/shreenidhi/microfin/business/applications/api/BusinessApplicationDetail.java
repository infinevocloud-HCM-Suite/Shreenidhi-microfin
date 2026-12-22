package com.shreenidhi.microfin.business.applications.api;

import com.shreenidhi.microfin.core.pipeline.ApplicationStatus;
import com.shreenidhi.microfin.core.pipeline.StageStatus;
import com.shreenidhi.microfin.core.products.api.InterestMethod;
import com.shreenidhi.microfin.core.products.api.RateBasis;
import com.shreenidhi.microfin.core.products.api.RepaymentFrequency;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** Full detail response for a business loan application. */
public record BusinessApplicationDetail(
    Long id,
    Long version,
    String applicationNumber,
    Long customerId,
    String customerName,
    String customerPhone,
    String customerAadhaar,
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
    String rateOverriddenByName,
    Integer tenureMonths,
    String loanPurpose,
    boolean hasExistingLoan,
    BigDecimal existingLoanAmount,
    String existingLoanProvider,
    LocalDate existingLoanEndDate,
    String shopAddress,
    Integer yearsInBusiness,
    BigDecimal monthlyIncome,
    boolean termsAccepted,
    String currentStage,
    StageStatus stageStatus,
    ApplicationStatus status,
    String rejectionReason,
    LocalDate appliedOn,
    Long createdBy,
    String createdByName,
    LocalDateTime createdAt,
    List<GuarantorView> guarantors,
    List<ApplicationFileView> applicantFiles,
    List<ApplicationFileView> files
) {
}
