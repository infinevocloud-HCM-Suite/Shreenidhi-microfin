package com.shreenidhi.microfin.business.applications.domain;

import com.shreenidhi.microfin.business.applications.api.ApplicationFileSource;
import com.shreenidhi.microfin.common.persistence.AuditedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Insert-only per-file check inside a document verification round ({@code sn_business.document_check}). */
@Entity
@Table(catalog = "sn_business", name = "document_check")
@Getter
@Setter
@NoArgsConstructor
public class DocumentCheck extends AuditedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "verification_id", nullable = false)
    private Long verificationId;

    @Enumerated(EnumType.STRING)
    @Column(name = "file_source", nullable = false, length = 20)
    private ApplicationFileSource fileSource;

    @Column(name = "file_id", nullable = false)
    private Long fileId;

    @Enumerated(EnumType.STRING)
    @Column(name = "result", nullable = false, length = 20)
    private DocCheckResult result;

    @Column(name = "remarks", length = 300)
    private String remarks;
}
