package com.shreenidhi.microfin.core.masters.api;

import com.shreenidhi.microfin.common.security.RoleLoanType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** Request payload for creating a branch (T-23 §6). */
public record BranchRequest(
    @NotBlank String code,
    @NotBlank String name,
    @NotNull Long regionId,
    @NotNull RoleLoanType branchType,
    String address,
    String phone,
    String receiptPrefix
) {
}
