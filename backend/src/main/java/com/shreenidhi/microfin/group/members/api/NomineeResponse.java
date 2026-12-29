package com.shreenidhi.microfin.group.members.api;

import com.shreenidhi.microfin.group.members.domain.MemberGender;
import com.shreenidhi.microfin.group.members.domain.MemberMaritalStatus;
import java.time.LocalDate;

/** Nominee details returned inside {@link MemberResponse}. */
public record NomineeResponse(
    Long id,
    String name,
    String relation,
    String relationLabel,
    String relationOther,
    String fatherName,
    String motherName,
    String spouseName,
    LocalDate dateOfBirth,
    MemberGender gender,
    MemberMaritalStatus maritalStatus,
    String occupationDetails,
    String phone,
    String aadhaarNumber,
    String panNumber,
    String addressLine1,
    String addressLine2,
    String pincode
) {
}
