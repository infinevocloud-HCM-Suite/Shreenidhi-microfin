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
import java.time.LocalDateTime;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Shared column mapping for {@code receipt_reversal_request} in {@code sn_business} and {@code sn_group}. */
@Getter
@Setter
@NoArgsConstructor
@MappedSuperclass
public abstract class ReversalRequestBase extends AuditedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "loan_id", nullable = false)
    private Long loanId;

    @Column(name = "receipt_id", nullable = false)
    private Long receiptId;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, length = 20)
    private ReversalKind kind;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private ReversalStatus status = ReversalStatus.PENDING;

    @Column(name = "reason", nullable = false, length = 500)
    private String reason;

    @Column(name = "requested_by", nullable = false)
    private Long requestedBy;

    @Column(name = "requested_at", nullable = false)
    private LocalDateTime requestedAt;

    @Column(name = "decided_by")
    private Long decidedBy;

    @Column(name = "decided_at")
    private LocalDateTime decidedAt;

    @Column(name = "decision_note", length = 500)
    private String decisionNote;

    @Column(name = "reversal_receipt_id")
    private Long reversalReceiptId;

    @Column(name = "bounce_charge_id")
    private Long bounceChargeId;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    /** Initializes a pre-approved request row for legacy migration replay (T-38 §5). */
    public void initApprovedForReplay(
        Long loanId,
        Long receiptId,
        String reason,
        Long systemUserId,
        LocalDateTime now
    ) {
        this.loanId = loanId;
        this.receiptId = receiptId;
        this.kind = ReversalKind.CORRECTION;
        this.status = ReversalStatus.APPROVED;
        this.reason = reason;
        this.requestedBy = systemUserId;
        this.requestedAt = now;
        this.decidedBy = systemUserId;
        this.decidedAt = now;
    }
}
