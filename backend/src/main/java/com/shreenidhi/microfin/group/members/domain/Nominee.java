package com.shreenidhi.microfin.group.members.domain;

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
import lombok.Getter;
import lombok.Setter;

/** Group member nominee record (0..1 per member) in {@code sn_group.nominee} (T-54 V26). */
@Entity
@Table(catalog = "sn_group", name = "nominee")
@Getter
@Setter
public class Nominee extends AuditedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "member_id", nullable = false, unique = true)
    private Long memberId;

    @Column(name = "name", nullable = false, length = 150)
    private String name;

    @Column(name = "relation", nullable = false, length = 40)
    private String relation;

    @Column(name = "relation_other", length = 100)
    private String relationOther;

    @Column(name = "father_name", length = 150)
    private String fatherName;

    @Column(name = "mother_name", length = 150)
    private String motherName;

    @Column(name = "spouse_name", length = 150)
    private String spouseName;

    @Column(name = "date_of_birth")
    private LocalDate dateOfBirth;

    @Enumerated(EnumType.STRING)
    @Column(name = "gender", length = 10)
    private MemberGender gender;

    @Enumerated(EnumType.STRING)
    @Column(name = "marital_status", length = 10)
    private MemberMaritalStatus maritalStatus;

    @Column(name = "occupation_details", length = 255)
    private String occupationDetails;

    @Column(name = "phone", length = 10, columnDefinition = "CHAR(10)")
    private String phone;

    @Column(name = "aadhaar_number", length = 12, columnDefinition = "CHAR(12)")
    private String aadhaarNumber;

    @Column(name = "pan_number", length = 10, columnDefinition = "CHAR(10)")
    private String panNumber;

    @Column(name = "address_line1", length = 250)
    private String addressLine1;

    @Column(name = "address_line2", length = 250)
    private String addressLine2;

    @Column(name = "pincode", length = 6, columnDefinition = "CHAR(6)")
    private String pincode;

    @Column(name = "migrated_from", length = 50, unique = true)
    private String migratedFrom;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;
}
