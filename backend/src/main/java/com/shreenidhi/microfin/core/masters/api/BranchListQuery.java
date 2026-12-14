package com.shreenidhi.microfin.core.masters.api;

import com.shreenidhi.microfin.common.security.RoleLoanType;

/** Filter and paging parameters for {@code GET /api/branches}. */
public record BranchListQuery(
    String q,
    Long stateId,
    Long regionId,
    RoleLoanType branchType,
    Boolean active,
    int page,
    int size
) {
}
