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
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Shared column mapping for {@code loan_charge} in {@code sn_business} and {@code sn_group}. */
@Getter
@Setter
@NoArgsConstructor
@MappedSuperclass
public abstract class LoanChargeBase extends AuditedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "loan_id", nullable = false)
    private Long loanId;

    @Enumerated(EnumType.STRING)
    @Column(name = "charge_type", nullable = false, length = 30)
    private ChargeType chargeType;

    @Column(name = "installment_id")
    private Long installmentId;

    @Column(name = "period_key", length = 20)
    private String periodKey;

    @Column(name = "amount", nullable = false, precision = 15, scale = 2)
    private BigDecimal amount = BigDecimal.ZERO;

    @Column(name = "paid_amount", nullable = false, precision = 15, scale = 2)
    private BigDecimal paidAmount = BigDecimal.ZERO;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private ChargeStatus status = ChargeStatus.OPEN;

    @Column(name = "reason", length = 500)
    private String reason;

    @Column(name = "approved_by")
    private Long approvedBy;

    @Column(name = "charged_on", nullable = false)
    private LocalDate chargedOn;

    @Column(name = "reverses_charge_id")
    private Long reversesChargeId;
}
