package com.shreenidhi.microfin.ledger.domain;

import com.shreenidhi.microfin.common.persistence.AuditedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.MappedSuperclass;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Shared column mapping for {@code loan_account} in {@code sn_business} and {@code sn_group}. */
@Getter
@Setter
@NoArgsConstructor
@MappedSuperclass
public abstract class LoanAccountBase extends AuditedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "application_id", nullable = false)
    private Long applicationId;

    @Column(name = "loan_number", nullable = false, length = 30)
    private String loanNumber;

    @Column(name = "borrower_id", nullable = false)
    private Long borrowerId;

    @Column(name = "branch_id", nullable = false)
    private Long branchId;

    @Column(name = "product_id", nullable = false)
    private Long productId;

    @Column(name = "principal", nullable = false, precision = 15, scale = 2)
    private BigDecimal principal = BigDecimal.ZERO;

    @Column(name = "interest_rate", nullable = false, precision = 9, scale = 4)
    private BigDecimal interestRate;

    @Enumerated(EnumType.STRING)
    @Column(name = "rate_basis", nullable = false, length = 30)
    private RateBasis rateBasis;

    @Enumerated(EnumType.STRING)
    @Column(name = "interest_method", nullable = false, length = 30)
    private InterestMethod interestMethod = InterestMethod.FLAT;

    @Column(name = "tenure_months", nullable = false)
    private int tenureMonths;

    @Enumerated(EnumType.STRING)
    @Column(name = "repayment_frequency", nullable = false, length = 30)
    private RepaymentFrequency repaymentFrequency;

    @Column(name = "total_interest", nullable = false, precision = 15, scale = 2)
    private BigDecimal totalInterest = BigDecimal.ZERO;

    @Column(name = "total_receivable", nullable = false, precision = 15, scale = 2)
    private BigDecimal totalReceivable = BigDecimal.ZERO;

    @Column(name = "instalment_amount", nullable = false, precision = 15, scale = 2)
    private BigDecimal instalmentAmount = BigDecimal.ZERO;

    @Column(name = "instalment_count", nullable = false)
    private int instalmentCount;

    @Column(name = "disbursed_on", nullable = false)
    private LocalDate disbursedOn;

    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;

    @Column(name = "end_date", nullable = false)
    private LocalDate endDate;

    @Column(name = "penalty_start_date")
    private LocalDate penaltyStartDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private LoanStatus status = LoanStatus.ACTIVE;

    @Column(name = "status_changed_at", nullable = false)
    private LocalDateTime statusChangedAt;

    @Column(name = "closed_on")
    private LocalDate closedOn;

    @Column(name = "parent_loan_id")
    private Long parentLoanId;

    @Column(name = "migrated_from", length = 50)
    private String migratedFrom;

    @Column(name = "cached_outstanding", precision = 15, scale = 2)
    private BigDecimal cachedOutstanding;
}
