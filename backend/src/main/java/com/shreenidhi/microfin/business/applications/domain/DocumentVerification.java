package com.shreenidhi.microfin.business.applications.domain;

import com.shreenidhi.microfin.common.persistence.AuditedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Insert-only document verification round ({@code sn_business.document_verification}). */
@Entity
@Table(catalog = "sn_business", name = "document_verification")
@Getter
@Setter
@NoArgsConstructor
public class DocumentVerification extends AuditedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "application_id", nullable = false)
    private Long applicationId;

    @Column(name = "round_no", nullable = false)
    private int roundNo;

    @Enumerated(EnumType.STRING)
    @Column(name = "result", nullable = false, length = 20)
    private DocVerificationResult result;

    @Column(name = "remarks", length = 500)
    private String remarks;

    @Column(name = "verified_by", nullable = false)
    private Long verifiedBy;

    @Column(name = "verified_on", nullable = false)
    private LocalDate verifiedOn;

    @Column(name = "verified_at", nullable = false)
    private LocalDateTime verifiedAt;
}
