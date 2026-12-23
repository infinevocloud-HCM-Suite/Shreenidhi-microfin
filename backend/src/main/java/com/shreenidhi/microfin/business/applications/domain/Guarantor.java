package com.shreenidhi.microfin.business.applications.domain;

import com.shreenidhi.microfin.common.persistence.AuditedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import lombok.Getter;
import lombok.Setter;

/** Guarantor attached to a business loan application in {@code sn_business.guarantor}. */
@Entity
@Table(catalog = "sn_business", name = "guarantor")
@Getter
@Setter
public class Guarantor extends AuditedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "application_id", nullable = false)
    private Long applicationId;

    @Column(name = "seq_no", nullable = false)
    private int seqNo;

    @Column(name = "customer_id")
    private Long customerId;

    @Column(name = "name", nullable = false, length = 150)
    private String name;

    @Column(name = "phone", nullable = false, length = 10, columnDefinition = "CHAR(10)")
    private String phone;

    @Column(name = "aadhaar_number", nullable = false, length = 12, columnDefinition = "CHAR(12)")
    private String aadhaarNumber;

    @Column(name = "pan_number", length = 10, columnDefinition = "CHAR(10)")
    private String panNumber;

    @Column(name = "relation", nullable = false, length = 40)
    private String relation;

    @Column(name = "relation_other", length = 100)
    private String relationOther;

    @Column(name = "occupation", length = 100)
    private String occupation;

    @Column(name = "address", length = 500)
    private String address;

    @Column(name = "active", nullable = false)
    private boolean active = true;

    @Column(name = "deactivated_at")
    private LocalDateTime deactivatedAt;

    @Column(name = "deactivated_by")
    private Long deactivatedBy;
}
