package com.shreenidhi.microfin.group.members.api;

import com.shreenidhi.microfin.group.members.domain.MemberGender;
import com.shreenidhi.microfin.group.members.domain.MemberMaritalStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;

/** Request payload to create a group member and their mandatory nominee. */
public record MemberCreateRequest(
    @NotNull Long branchId,
    @NotBlank @Size(max = 80) String firstName,
    @Size(max = 80) String middleName,
    @NotBlank @Size(max = 80) String lastName,
    @Size(max = 150) String fatherName,
    @Size(max = 150) String motherName,
    @Size(max = 150) String spouseName,
    @NotNull LocalDate dateOfBirth,
    MemberGender gender,
    MemberMaritalStatus maritalStatus,
    @Size(max = 40) String religion,
    @Size(max = 40) String category,
    @Size(max = 80) String subCaste,
    @NotBlank @Size(max = 20) String phone,
    @NotBlank @Size(max = 20) String aadhaarNumber,
    @NotBlank @Size(max = 20) String panNumber,
    @Size(max = 40) String houseType,
    @NotBlank @Size(max = 250) String presentAddressLine1,
    @Size(max = 250) String presentAddressLine2,
    @NotBlank @Size(max = 10) String presentPincode,
    @Size(max = 250) String permanentAddressLine1,
    @Size(max = 250) String permanentAddressLine2,
    @Size(max = 10) String permanentPincode,
    @Min(0) Integer yearsAtAddress,
    @DecimalMin("0.00") BigDecimal monthlyIncome,
    @Size(max = 40) String occupation,
    @Size(max = 255) String occupationDetails,
    @Valid @NotNull NomineeCreateRequest nominee
) {
}
