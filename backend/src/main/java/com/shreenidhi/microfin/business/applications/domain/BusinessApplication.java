package com.shreenidhi.microfin.business.applications.domain;

import com.shreenidhi.microfin.common.persistence.AuditedEntity;
import com.shreenidhi.microfin.core.pipeline.ApplicationStatus;
import com.shreenidhi.microfin.core.pipeline.StageStatus;
import com.shreenidhi.microfin.core.products.api.InterestMethod;
import com.shreenidhi.microfin.core.products.api.RateBasis;
import com.shreenidhi.microfin.core.products.api.RepaymentFrequency;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.LocalDate;
import lombok.Getter;
import lombok.Setter;

/** Business loan application in {@code sn_business.loan_application}. */
@Entity
@Table(catalog = "sn_business", name = "loan_application")
@Getter
@Setter
public class BusinessApplication extends AuditedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "application_number", nullable = false, length = 30, unique = true)
    private String applicationNumber;

    @Column(name = "customer_id", nullable = false)
    private Long customerId;

    @Column(name = "branch_id", nullable = false)
    private Long branchId;

    @Column(name = "product_id", nullable = false)
    private Long productId;

    @Column(name = "requested_amount", nullable = false, precision = 15, scale = 2)
    private BigDecimal requestedAmount;

    @Column(name = "sanctioned_amount", precision = 15, scale = 2)
    private BigDecimal sanctionedAmount;

    @Column(name = "interest_rate", nullable = false, precision = 9, scale = 4)
    private BigDecimal interestRate;

    @Enumerated(EnumType.STRING)
    @Column(name = "rate_basis", nullable = false, length = 30)
    private RateBasis rateBasis;

    @Enumerated(EnumType.STRING)
    @Column(name = "interest_method", nullable = false, length = 30)
    private InterestMethod interestMethod = InterestMethod.FLAT;

    @Enumerated(EnumType.STRING)
    @Column(name = "repayment_frequency", nullable = false, length = 30)
    private RepaymentFrequency repaymentFrequency = RepaymentFrequency.DAILY;

    @Column(name = "rate_overridden_by")
    private Long rateOverriddenBy;

    @Column(name = "tenure_months", nullable = false)
    private Integer tenureMonths;

    @Column(name = "loan_purpose", length = 200)
    private String loanPurpose;

    @Column(name = "has_existing_loan", nullable = false)
    private boolean hasExistingLoan;

    @Column(name = "existing_loan_amount", precision = 15, scale = 2)
    private BigDecimal existingLoanAmount;

    @Column(name = "existing_loan_provider", length = 150)
    private String existingLoanProvider;

    @Column(name = "existing_loan_end_date")
    private LocalDate existingLoanEndDate;

    @Column(name = "shop_address", length = 500)
    private String shopAddress;

    @Column(name = "years_in_business")
    private Integer yearsInBusiness;

    @Column(name = "monthly_income", precision = 15, scale = 2)
    private BigDecimal monthlyIncome;

    @Column(name = "terms_accepted", nullable = false)
    private boolean termsAccepted;

    @Column(name = "current_stage", length = 30)
    private String currentStage;

    @Enumerated(EnumType.STRING)
    @Column(name = "stage_status", nullable = false, length = 20)
    private StageStatus stageStatus = StageStatus.PENDING;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private ApplicationStatus status = ApplicationStatus.IN_PROGRESS;

    @Column(name = "rejection_reason", length = 500)
    private String rejectionReason;

    @Column(name = "applied_on", nullable = false)
    private LocalDate appliedOn;

    @Column(name = "migrated_from", length = 50, unique = true)
    private String migratedFrom;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;
}
