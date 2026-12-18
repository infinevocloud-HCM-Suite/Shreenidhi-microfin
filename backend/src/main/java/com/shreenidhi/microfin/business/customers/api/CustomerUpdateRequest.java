package com.shreenidhi.microfin.business.customers.api;

import com.shreenidhi.microfin.business.customers.domain.Gender;
import com.shreenidhi.microfin.business.customers.domain.MaritalStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Request payload to update non-identity fields of a business customer. */
public record CustomerUpdateRequest(
    @NotNull Long version,
    @NotNull Gender gender,
    @NotNull MaritalStatus maritalStatus,
    @Size(max = 254) String email,
    @NotBlank @Size(max = 500) String address,
    @NotBlank @Size(max = 100) String district,
    @NotNull Long stateId,
    @NotBlank @Size(max = 15) String pincode,
    @Size(max = 150) String businessName,
    @Size(max = 40) String businessType
) {
}
