package com.shreenidhi.microfin.core.identity.api;

import com.shreenidhi.microfin.common.security.RoleLoanType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;

/** Payload for updating a custom RBAC role ({@code PUT /api/roles/{id}}). */
public record RoleUpdateRequest(
    @NotBlank @Size(min = 2, max = 80) String name,
    @Size(max = 255) String description,
    @NotNull RoleLoanType appliesTo,
    Boolean singleBranch,
    @NotNull @Size(max = 500) List<@Valid GrantRequest> grants,
    @DecimalMin("0.00") @Digits(integer = 13, fraction = 2) BigDecimal penaltyWaiveLimit
) {
    public RoleUpdateRequest(
        String name,
        String description,
        RoleLoanType appliesTo,
        Boolean singleBranch,
        List<GrantRequest> grants
    ) {
        this(name, description, appliesTo, singleBranch, grants, null);
    }
}

