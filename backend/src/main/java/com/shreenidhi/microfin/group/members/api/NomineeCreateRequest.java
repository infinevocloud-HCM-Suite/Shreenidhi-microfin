package com.shreenidhi.microfin.group.members.api;

import com.shreenidhi.microfin.group.members.domain.MemberGender;
import com.shreenidhi.microfin.group.members.domain.MemberMaritalStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;

/** Mandatory nominee payload when creating a new group member. */
public record NomineeCreateRequest(
    @NotBlank @Size(max = 150) String name,
    @NotBlank @Size(max = 40) String relation,
    @NotNull LocalDate dateOfBirth,
    @NotBlank @Size(max = 20) String phone,
    @NotBlank @Size(max = 20) String aadhaarNumber,
    @Size(max = 100) String relationOther,
    @Size(max = 150) String fatherName,
    @Size(max = 150) String motherName,
    @Size(max = 150) String spouseName,
    MemberGender gender,
    MemberMaritalStatus maritalStatus,
    @Size(max = 255) String occupationDetails,
    @Size(max = 20) String panNumber,
    @Size(max = 250) String addressLine1,
    @Size(max = 250) String addressLine2,
    @Size(max = 10) String pincode
) {
}
