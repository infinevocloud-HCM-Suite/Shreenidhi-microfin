package com.shreenidhi.microfin.business.customers.domain;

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
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.Getter;
import lombok.Setter;

/** Business customer master record in {@code sn_business.customer}. */
@Entity
@Table(catalog = "sn_business", name = "customer")
@Getter
@Setter
public class Customer extends AuditedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "customer_number", nullable = false, length = 30, unique = true)
    private String customerNumber;

    @Column(name = "aadhaar_number", length = 12, unique = true, columnDefinition = "CHAR(12)")
    private String aadhaarNumber;

    @Column(name = "pan_number", length = 10, unique = true, columnDefinition = "CHAR(10)")
    private String panNumber;

    @Column(name = "name", nullable = false, length = 150)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "gender", length = 10)
    private Gender gender;

    @Column(name = "date_of_birth")
    private LocalDate dateOfBirth;

    @Enumerated(EnumType.STRING)
    @Column(name = "marital_status", length = 10)
    private MaritalStatus maritalStatus;

    @Column(name = "phone", length = 10, columnDefinition = "CHAR(10)")
    private String phone;

    @Column(name = "phone_key", length = 10, insertable = false, updatable = false, columnDefinition = "CHAR(10)")
    private String phoneKey;

    @Column(name = "email", length = 254)
    private String email;

    @Column(name = "address", length = 500)
    private String address;

    @Column(name = "district", length = 100)
    private String district;

    @Column(name = "state_id")
    private Long stateId;

    @Column(name = "pincode", length = 6, columnDefinition = "CHAR(6)")
    private String pincode;

    @Column(name = "business_name", length = 150)
    private String businessName;

    @Column(name = "business_type", length = 40)
    private String businessType;

    @Column(name = "branch_id", nullable = false)
    private Long branchId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 12)
    private CustomerStatus status = CustomerStatus.ACTIVE;

    @Column(name = "status_reason", length = 200)
    private String statusReason;

    @Column(name = "status_changed_at")
    private LocalDateTime statusChangedAt;

    @Column(name = "status_changed_by")
    private Long statusChangedBy;

    @Column(name = "needs_review", nullable = false)
    private boolean needsReview;

    @Column(name = "migrated_from", length = 50, unique = true)
    private String migratedFrom;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;
}
