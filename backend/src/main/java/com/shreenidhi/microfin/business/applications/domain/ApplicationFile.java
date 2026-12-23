package com.shreenidhi.microfin.business.applications.domain;

import com.shreenidhi.microfin.common.persistence.AuditedEntity;
import com.shreenidhi.microfin.core.products.api.DocumentAppliesTo;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import lombok.Getter;
import lombok.Setter;

/** Guarantor or shop file metadata in {@code sn_business.application_file}. */
@Entity
@Table(catalog = "sn_business", name = "application_file")
@Getter
@Setter
public class ApplicationFile extends AuditedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "application_id", nullable = false)
    private Long applicationId;

    @Column(name = "guarantor_id")
    private Long guarantorId;

    @Enumerated(EnumType.STRING)
    @Column(name = "applies_to", nullable = false, length = 20)
    private DocumentAppliesTo appliesTo;

    @Column(name = "file_type", nullable = false, length = 40)
    private String fileType;

    @Column(name = "storage_key", nullable = false, length = 255, unique = true)
    private String storageKey;

    @Column(name = "file_name", nullable = false, length = 255)
    private String fileName;

    @Column(name = "content_type", nullable = false, length = 50)
    private String contentType;

    @Column(name = "size_bytes", nullable = false)
    private Long sizeBytes;

    @Column(name = "original_size_bytes", nullable = false)
    private Long originalSizeBytes;

    @Column(name = "sha256", nullable = false, length = 64, columnDefinition = "CHAR(64)")
    private String sha256;

    @Column(name = "uploaded_at", nullable = false)
    private LocalDateTime uploadedAt;

    @Column(name = "active", nullable = false)
    private boolean active = true;

    @Column(name = "removed_at")
    private LocalDateTime removedAt;

    @Column(name = "removed_by")
    private Long removedBy;

    @Column(name = "remove_reason", length = 200)
    private String removeReason;

    @Column(name = "migrated_from", length = 50, unique = true)
    private String migratedFrom;
}
