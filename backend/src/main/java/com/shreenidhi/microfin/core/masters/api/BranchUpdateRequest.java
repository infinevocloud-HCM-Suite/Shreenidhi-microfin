package com.shreenidhi.microfin.core.masters.api;

import com.shreenidhi.microfin.common.security.RoleLoanType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** Request payload for updating a branch; code is immutable (T-23 §6). */
public record BranchUpdateRequest(
    @NotBlank String name,
    @NotNull Long regionId,
    @NotNull RoleLoanType branchType,
    String address,
    String phone,
    String receiptPrefix
) {
}
