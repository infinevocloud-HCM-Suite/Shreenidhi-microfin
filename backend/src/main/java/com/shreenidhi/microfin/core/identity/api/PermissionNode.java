package com.shreenidhi.microfin.core.identity.api;

import com.shreenidhi.microfin.common.security.PermissionKind;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import java.util.List;

/** Tree node DTO representing a permission entry and its nested child permissions. */
public record PermissionNode(
    String code,
    PermissionKind kind,
    String label,
    RoleLoanType loanType,
    int sortOrder,
    boolean scopeApplies,
    List<PermissionNode> children
) {

    public PermissionNode {
        children = children == null ? List.of() : List.copyOf(children);
    }
}

