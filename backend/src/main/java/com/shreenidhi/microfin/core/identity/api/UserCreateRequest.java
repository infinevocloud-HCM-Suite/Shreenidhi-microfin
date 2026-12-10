package com.shreenidhi.microfin.core.identity.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.Set;

/** Payload for creating a staff user ({@code POST /api/users}). */
public record UserCreateRequest(
    @NotBlank @Size(max = 100) String username,
    @Size(max = 120) String email,
    @Size(max = 20) String phone,
    @NotBlank @Size(max = 60) String firstName,
    @Size(max = 60) String lastName,
    @Size(max = 20) String employeeCode,
    @Size(max = 60) String designation,
    @NotEmpty Set<Long> roleIds,
    @NotNull Set<Long> branchIds,
    Long primaryBranchId
) {
}

