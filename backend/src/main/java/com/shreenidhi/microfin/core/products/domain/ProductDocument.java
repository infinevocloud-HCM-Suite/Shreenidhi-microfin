package com.shreenidhi.microfin.core.products.domain;

import com.shreenidhi.microfin.common.persistence.AuditedEntity;
import com.shreenidhi.microfin.core.products.api.DocumentAppliesTo;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Required or optional checklist document for a product stage ({@code sn_core.product_document}). */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(catalog = "sn_core", name = "product_document")
public class ProductDocument extends AuditedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_id", nullable = false)
    private LoanProduct product;

    @Column(name = "stage_code", nullable = false, length = 30)
    private String stageCode;

    @Column(name = "document_type", nullable = false, length = 40)
    private String documentType;

    @Enumerated(EnumType.STRING)
    @Column(name = "applies_to", nullable = false, length = 30)
    private DocumentAppliesTo appliesTo;

    @Column(name = "mandatory", nullable = false)
    private boolean mandatory = true;
}
