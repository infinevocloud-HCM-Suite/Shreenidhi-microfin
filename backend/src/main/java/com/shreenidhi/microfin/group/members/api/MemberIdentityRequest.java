package com.shreenidhi.microfin.group.members.api;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;

/** Request payload for identity-protected member and nominee fields (requires {@code member.edit_identity}). */
public record MemberIdentityRequest(
    @NotNull Long version,
    @Size(max = 80) String firstName,
    @Size(max = 80) String lastName,
    Boolean clearLastName,
    LocalDate dateOfBirth,
    @Size(max = 20) String aadhaarNumber,
    @Size(max = 20) String phone,
    @Size(max = 20) String panNumber,
    Boolean clearPan,
    @Size(max = 20) String nomineeAadhaarNumber,
    @Size(max = 20) String nomineePanNumber,
    Boolean clearNomineePan,
    String reason
) {
}
