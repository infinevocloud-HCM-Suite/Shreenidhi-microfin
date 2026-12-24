package com.shreenidhi.microfin.group.members.api;

import com.shreenidhi.microfin.group.members.domain.MemberGender;
import com.shreenidhi.microfin.group.members.domain.MemberMaritalStatus;
import com.shreenidhi.microfin.group.members.domain.MemberStatus;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** Full member detail response with optional nominee. */
public record MemberResponse(
    Long id,
    String memberNumber,
    String firstName,
    String middleName,
    String lastName,
    String name,
    String fatherName,
    String motherName,
    String spouseName,
    LocalDate dateOfBirth,
    MemberGender gender,
    MemberMaritalStatus maritalStatus,
    String religion,
    String category,
    String subCaste,
    String phone,
    String aadhaarNumber,
    String panNumber,
    String houseType,
    String presentAddressLine1,
    String presentAddressLine2,
    String presentPincode,
    String permanentAddressLine1,
    String permanentAddressLine2,
    String permanentPincode,
    Integer yearsAtAddress,
    BigDecimal monthlyIncome,
    String occupation,
    String occupationLabel,
    String occupationDetails,
    Long branchId,
    String branchName,
    MemberStatus status,
    String statusReason,
    boolean needsReview,
    Long version,
    LocalDateTime createdAt,
    NomineeResponse nominee
) {
}
