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
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.Getter;
import lombok.Setter;

/** Group member master record in {@code sn_group.member} (schema created by T-54 V26). */
@Entity
@Table(catalog = "sn_group", name = "member")
@Getter
@Setter
public class Member extends AuditedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "member_number", nullable = false, length = 30, unique = true)
    private String memberNumber;

    @Column(name = "aadhaar_number", length = 12, unique = true, columnDefinition = "CHAR(12)")
    private String aadhaarNumber;

    @Column(name = "pan_number", length = 10, columnDefinition = "CHAR(10)")
    private String panNumber;

    @Column(name = "first_name", nullable = false, length = 80)
    private String firstName;

    @Column(name = "middle_name", length = 80)
    private String middleName;

    @Column(name = "last_name", length = 80)
    private String lastName;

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

    @Column(name = "religion", length = 40)
    private String religion;

    @Column(name = "category", length = 40)
    private String category;

    @Column(name = "sub_caste", length = 80)
    private String subCaste;

    @Column(name = "phone", length = 10, columnDefinition = "CHAR(10)")
    private String phone;

    @Column(name = "house_type", length = 40)
    private String houseType;

    @Column(name = "present_address_line1", length = 250)
    private String presentAddressLine1;

    @Column(name = "present_address_line2", length = 250)
    private String presentAddressLine2;

    @Column(name = "present_pincode", length = 6, columnDefinition = "CHAR(6)")
    private String presentPincode;

    @Column(name = "permanent_address_line1", length = 250)
    private String permanentAddressLine1;

    @Column(name = "permanent_address_line2", length = 250)
    private String permanentAddressLine2;

    @Column(name = "permanent_pincode", length = 6, columnDefinition = "CHAR(6)")
    private String permanentPincode;

    @Column(name = "years_at_address")
    private Integer yearsAtAddress;

    @Column(name = "monthly_income", precision = 15, scale = 2)
    private BigDecimal monthlyIncome;

    @Column(name = "occupation", length = 40)
    private String occupation;

    @Column(name = "occupation_details", length = 255)
    private String occupationDetails;

    @Column(name = "branch_id", nullable = false)
    private Long branchId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 12)
    private MemberStatus status = MemberStatus.ACTIVE;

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

    /** Full display name combining first, optional middle, and optional last name. */
    public String displayName() {
        return Stream.of(firstName, middleName, lastName)
            .filter(Objects::nonNull)
            .map(String::trim)
            .filter(s -> !s.isEmpty())
            .collect(Collectors.joining(" "));
    }
}
