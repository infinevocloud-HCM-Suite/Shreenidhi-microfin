package com.shreenidhi.microfin.group.members.api;

import com.shreenidhi.microfin.group.members.domain.MemberGender;
import com.shreenidhi.microfin.group.members.domain.MemberMaritalStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;

/** Non-identity nominee fields editable via {@code member.edit}. */
public record NomineeUpdateRequest(
    @NotBlank @Size(max = 150) String name,
    @NotBlank @Size(max = 40) String relation,
    @Size(max = 100) String relationOther,
    @Size(max = 150) String fatherName,
    @Size(max = 150) String motherName,
    @Size(max = 150) String spouseName,
    LocalDate dateOfBirth,
    MemberGender gender,
    MemberMaritalStatus maritalStatus,
    @Size(max = 255) String occupationDetails,
    @Size(max = 20) String phone,
    @Size(max = 250) String addressLine1,
    @Size(max = 250) String addressLine2,
    @Size(max = 10) String pincode
) {
}
