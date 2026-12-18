package com.shreenidhi.microfin.business.customers.api;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;

/** Request payload to update identity fields of a business customer with an audit reason. */
public record CustomerIdentityRequest(
    @NotNull Long version,
    @Size(max = 150) String name,
    LocalDate dateOfBirth,
    @Size(max = 25) String aadhaarNumber,
    @Size(max = 30) String phone,
    @Size(max = 20) String panNumber,
    String reason
) {
}
