package com.shreenidhi.microfin.business.applications.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Guarantor input payload for business loan application create and update. */
public record GuarantorInput(
    @NotBlank @Size(min = 2, max = 150) String name,
    @NotBlank String phone,
    @NotBlank String aadhaarNumber,
    String panNumber,
    @NotBlank @Size(max = 40) String relation,
    @Size(max = 100) String relationOther,
    @Size(max = 100) String occupation,
    @Size(max = 500) String address
) {
}
