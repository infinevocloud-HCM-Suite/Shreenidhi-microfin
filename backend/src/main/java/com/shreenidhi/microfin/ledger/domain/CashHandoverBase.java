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

/** Shared column mapping for {@code cash_handover} in {@code sn_business} and {@code sn_group}. */
@Getter
@Setter
@NoArgsConstructor
@MappedSuperclass
public abstract class CashHandoverBase extends AuditedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "agent_user_id", nullable = false)
    private Long agentUserId;

    @Column(name = "branch_id", nullable = false)
    private Long branchId;

    @Column(name = "handover_date", nullable = false)
    private LocalDate handoverDate;

    @Column(name = "opening_balance", nullable = false, precision = 15, scale = 2)
    private BigDecimal openingBalance = BigDecimal.ZERO;

    @Column(name = "cash_collected", nullable = false, precision = 15, scale = 2)
    private BigDecimal cashCollected = BigDecimal.ZERO;

    @Column(name = "cash_handed", nullable = false, precision = 15, scale = 2)
    private BigDecimal cashHanded = BigDecimal.ZERO;

    @Column(name = "declared_amount", precision = 15, scale = 2)
    private BigDecimal declaredAmount;

    @Column(name = "declared_at")
    private LocalDateTime declaredAt;

    @Column(name = "shortfall", nullable = false, precision = 15, scale = 2)
    private BigDecimal shortfall = BigDecimal.ZERO;

    @Column(name = "received_by")
    private Long receivedBy;

    @Column(name = "received_at")
    private LocalDateTime receivedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private HandoverStatus status = HandoverStatus.OPEN;

    @Column(name = "remarks", length = 500)
    private String remarks;
}
