package com.shreenidhi.microfin.core.identity.api;

import java.time.OffsetDateTime;
import java.util.List;

/** Paged staff summary row returned by {@code GET /api/users}. */
public record UserSummary(
    Long id,
    String username,
    String displayName,
    String employeeCode,
    String designation,
    List<String> roleNames,
    String primaryBranchName,
    boolean active,
    OffsetDateTime lastLoginAt
) {

    public UserSummary {
        roleNames = roleNames == null ? List.of() : List.copyOf(roleNames);
    }
}

