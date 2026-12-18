package com.shreenidhi.microfin.core.identity.api;

import java.util.List;

/** Active role and scoped branch options for the user add/edit form. */
public record UserFormOptions(List<RoleRef> roles, List<BranchRef> branches) {

    public UserFormOptions {
        roles = roles == null ? List.of() : List.copyOf(roles);
        branches = branches == null ? List.of() : List.copyOf(branches);
    }
}

