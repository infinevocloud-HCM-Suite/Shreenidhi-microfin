package com.shreenidhi.microfin.ledger.domain;

import com.shreenidhi.microfin.common.persistence.AuditedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Shared column mapping for {@code foreclosure} in {@code sn_business} and {@code sn_group} (T-12 §5). */
@Getter
@Setter
@NoArgsConstructor
@MappedSuperclass
public abstract class ForeclosureBase extends AuditedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "loan_id", nullable = false)
    private Long loanId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private ForeclosureStatus status = ForeclosureStatus.REQUESTED;

    @Column(name = "requested_on", nullable = false)
    private LocalDate requestedOn;

    @Column(name = "requested_by", nullable = false)
    private Long requestedBy;

    @Column(name = "requested_at", nullable = false)
    private LocalDateTime requestedAt;

    @Column(name = "request_remarks", length = 500)
    private String requestRemarks;

    @Column(name = "quote_date", nullable = false)
    private LocalDate quoteDate;

    @Column(name = "principal_outstanding", nullable = false, precision = 15, scale = 2)
    private BigDecimal principalOutstanding = BigDecimal.ZERO;

    @Column(name = "interest_unpaid", nullable = false, precision = 15, scale = 2)
    private BigDecimal interestUnpaid = BigDecimal.ZERO;

    @Column(name = "unearned_interest", nullable = false, precision = 15, scale = 2)
    private BigDecimal unearnedInterest = BigDecimal.ZERO;

    @Column(name = "rebate_computed", nullable = false, precision = 15, scale = 2)
    private BigDecimal rebateComputed = BigDecimal.ZERO;

    @Column(name = "rebate_amount", nullable = false, precision = 15, scale = 2)
    private BigDecimal rebateAmount = BigDecimal.ZERO;

    @Column(name = "penalty_outstanding", nullable = false, precision = 15, scale = 2)
    private BigDecimal penaltyOutstanding = BigDecimal.ZERO;

    @Column(name = "fee_outstanding", nullable = false, precision = 15, scale = 2)
    private BigDecimal feeOutstanding = BigDecimal.ZERO;

    @Column(name = "total_outstanding", nullable = false, precision = 15, scale = 2)
    private BigDecimal totalOutstanding = BigDecimal.ZERO;

    @Column(name = "settlement_amount", nullable = false, precision = 15, scale = 2)
    private BigDecimal settlementAmount = BigDecimal.ZERO;

    @Column(name = "rebate_overridden", nullable = false)
    private boolean rebateOverridden;

    @Column(name = "override_reason", length = 500)
    private String overrideReason;

    @Column(name = "approved_on")
    private LocalDate approvedOn;

    @Column(name = "decided_by")
    private Long decidedBy;

    @Column(name = "decided_at")
    private LocalDateTime decidedAt;

    @Column(name = "decision_note", length = 500)
    private String decisionNote;

    @Column(name = "receipt_id")
    private Long receiptId;

    @Column(name = "rebate_charge_id")
    private Long rebateChargeId;

    @Column(name = "settled_by")
    private Long settledBy;

    @Column(name = "settled_at")
    private LocalDateTime settledAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;
}
