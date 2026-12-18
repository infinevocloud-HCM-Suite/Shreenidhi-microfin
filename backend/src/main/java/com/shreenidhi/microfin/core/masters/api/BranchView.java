package com.shreenidhi.microfin.core.masters.api;

import com.shreenidhi.microfin.common.security.RoleLoanType;
import java.time.OffsetDateTime;

/** API representation of a branch master row (T-23 §6). */
public record BranchView(
    Long id,
    String code,
    String name,
    RoleLoanType branchType,
    Long regionId,
    String regionName,
    Long stateId,
    String stateName,
    boolean regionActive,
    String address,
    String phone,
    String receiptPrefix,
    boolean active,
    long activeUsers,
    Long openLoans,
    OffsetDateTime createdAt,
    OffsetDateTime updatedAt
) {
}
