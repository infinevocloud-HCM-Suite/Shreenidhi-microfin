package com.shreenidhi.microfin.core.identity.api;

import com.shreenidhi.microfin.common.security.RoleLoanType;
import java.time.OffsetDateTime;
import java.util.List;

/** Full role detail with granted permissions returned by role read and write endpoints. */
public record RoleDetail(
    Long id,
    String code,
    String name,
    String description,
    RoleLoanType appliesTo,
    boolean systemRole,
    boolean singleBranch,
    boolean active,
    List<GrantView> grants,
    OffsetDateTime updatedAt
) {

    public RoleDetail {
        grants = grants == null ? List.of() : List.copyOf(grants);
    }
}

