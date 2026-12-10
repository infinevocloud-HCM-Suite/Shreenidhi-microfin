package com.shreenidhi.microfin.core.identity.api;

/** Filter and paging query parameters for {@code GET /api/users}. */
public record UserListQuery(
    String q,
    Long branchId,
    Long roleId,
    Boolean active,
    int page,
    int size
) {
}

