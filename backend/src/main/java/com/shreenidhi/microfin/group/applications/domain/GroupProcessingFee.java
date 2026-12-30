package com.shreenidhi.microfin.group.applications.domain;

import com.shreenidhi.microfin.common.persistence.AuditedEntity;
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

/** Processing fee record for a group member loan application in {@code sn_group.processing_fee}. */
@Entity
@Table(catalog = "sn_group", name = "processing_fee")
@Getter
@Setter
public class GroupProcessingFee extends AuditedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "application_id", nullable = false, unique = true)
    private Long applicationId;

    @Column(name = "fee_percent", nullable = false, precision = 9, scale = 4)
    private BigDecimal feePercent;

    @Column(name = "fee_percent_overridden_by")
    private Long feePercentOverriddenBy;

    @Column(name = "fee_amount", nullable = false, precision = 15, scale = 2)
    private BigDecimal feeAmount = BigDecimal.ZERO;

    @Column(name = "gst_percent", precision = 9, scale = 4)
    private BigDecimal gstPercent;

    @Column(name = "gst_amount", nullable = false, precision = 15, scale = 2)
    private BigDecimal gstAmount = BigDecimal.ZERO;

    @Column(name = "other_fee_amount", nullable = false, precision = 15, scale = 2)
    private BigDecimal otherFeeAmount = BigDecimal.ZERO;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private GroupFeeStatus status = GroupFeeStatus.DUE;

    @Column(name = "amount_paid", nullable = false, precision = 15, scale = 2)
    private BigDecimal amountPaid = BigDecimal.ZERO;

    @Column(name = "paid_on")
    private LocalDate paidOn;

    @Column(name = "payment_mode", length = 30)
    private String paymentMode;

    @Column(name = "payment_reference", length = 80)
    private String paymentReference;

    @Column(name = "collected_by")
    private Long collectedBy;

    @Column(name = "remarks", length = 500)
    private String remarks;

    @Column(name = "charge_id")
    private Long chargeId;

    @Column(name = "receipt_id")
    private Long receiptId;

    @Column(name = "migrated_from", length = 50)
    private String migratedFrom;

    @Version
    @Column(name = "version", nullable = false)
    private long version;
}
