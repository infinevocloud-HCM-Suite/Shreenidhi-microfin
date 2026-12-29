package com.shreenidhi.microfin.business.applications.domain;

import com.shreenidhi.microfin.common.persistence.AuditedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.LocalDate;
import lombok.Getter;
import lombok.Setter;

/** Disbursement record for a business loan application in {@code sn_business.disbursement}. */
@Entity
@Table(catalog = "sn_business", name = "disbursement")
@Getter
@Setter
public class Disbursement extends AuditedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "application_id", nullable = false, unique = true)
    private Long applicationId;

    @Column(name = "loan_id", unique = true)
    private Long loanId;

    @Column(name = "disbursed_amount", nullable = false, precision = 15, scale = 2)
    private BigDecimal disbursedAmount;

    @Column(name = "disbursed_on", nullable = false)
    private LocalDate disbursedOn;

    @Column(name = "mode", nullable = false, length = 30)
    private String mode;

    @Column(name = "reference", length = 80)
    private String reference;

    @Column(name = "remarks", length = 500)
    private String remarks;

    @Column(name = "proof_file_id")
    private Long proofFileId;

    @Column(name = "collection_agent_user_id")
    private Long collectionAgentUserId;

    @Column(name = "disbursed_by", nullable = false)
    private Long disbursedBy;

    @Version
    @Column(name = "version", nullable = false)
    private long version;
}
