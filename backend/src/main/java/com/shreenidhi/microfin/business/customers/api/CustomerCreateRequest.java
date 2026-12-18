package com.shreenidhi.microfin.business.customers.api;

import com.shreenidhi.microfin.business.customers.domain.Gender;
import com.shreenidhi.microfin.business.customers.domain.MaritalStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;

/** Request payload to create a new business customer. */
public record CustomerCreateRequest(
    @NotNull Long branchId,
    @NotBlank @Size(max = 150) String name,
    @NotNull Gender gender,
    @NotNull MaritalStatus maritalStatus,
    @NotNull LocalDate dateOfBirth,
    @NotBlank @Size(max = 30) String phone,
    @Size(max = 254) String email,
    @NotBlank @Size(max = 500) String address,
    @NotBlank @Size(max = 100) String district,
    @NotNull Long stateId,
    @NotBlank @Size(max = 15) String pincode,
    @NotBlank @Size(max = 25) String aadhaarNumber,
    @NotBlank @Size(max = 20) String panNumber,
    @Size(max = 150) String businessName,
    @Size(max = 40) String businessType
) {
}
