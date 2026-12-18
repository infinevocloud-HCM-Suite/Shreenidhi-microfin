package com.shreenidhi.microfin.core.identity;

import com.shreenidhi.microfin.common.error.RuleViolation;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.core.auth.AccountPermissions;
import com.shreenidhi.microfin.core.identity.api.GrantRequest;
import com.shreenidhi.microfin.core.identity.domain.Permission;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Pure validation checks for a role's complete grant list (T-24 rule 6).
 * Reports all grant violations together in one pass.
 */
public final class RoleGrantChecks {

    private static final String FIELD = "grants";

    private RoleGrantChecks() {
    }

    /** Minimal permission metadata required for validating a grant set. */
    public record PermissionMeta(String code, String parentCode, RoleLoanType loanType, boolean scopeApplies) {
    }

    /** Builds a {@link PermissionMeta} map keyed by code from {@link Permission} entities. */
    public static Map<String, PermissionMeta> toMetaMap(List<Permission> permissions) {
        Map<Long, String> codeById = new HashMap<>();
        for (Permission p : permissions) {
            codeById.put(p.getId(), p.getCode());
        }
        Map<String, PermissionMeta> byCode = new HashMap<>();
        for (Permission p : permissions) {
            String parentCode = p.getParentId() == null ? null : codeById.get(p.getParentId());
            byCode.put(p.getCode(), new PermissionMeta(p.getCode(), parentCode, p.getLoanType(), p.isScopeApplies()));
        }
        return byCode;
    }

    /** Checks implicit, duplicate, unknown, loan-type fit, scope applicability, and parent closure on {@code grants}. */
    public static List<RuleViolation> validate(
        RoleLoanType appliesTo,
        List<GrantRequest> grants,
        Map<String, PermissionMeta> catalogue
    ) {
        if (grants == null || grants.isEmpty()) {
            return List.of();
        }
        Set<String> seen = new LinkedHashSet<>();
        Set<String> duplicateReported = new LinkedHashSet<>();
        List<RuleViolation> violations = new ArrayList<>();

        for (GrantRequest req : grants) {
            String code = req.code() == null ? "" : req.code().trim();
            if (!seen.add(code)) {
                if (duplicateReported.add(code)) {
                    violations.add(new RuleViolation(FIELD, "PERMISSION_DUPLICATE", "Duplicate permission: " + code));
                }
                continue;
            }
            if (AccountPermissions.IMPLICIT.contains(code)) {
                violations.add(new RuleViolation(
                    FIELD, "PERMISSION_IMPLICIT", "Implicit permission cannot be granted: " + code));
                continue;
            }
            PermissionMeta meta = catalogue.get(code);
            if (meta == null) {
                violations.add(new RuleViolation(FIELD, "PERMISSION_UNKNOWN", "Unknown permission: " + code));
                continue;
            }
            if (!RoleRules.fits(appliesTo, meta.loanType())) {
                violations.add(new RuleViolation(
                    FIELD,
                    "PERMISSION_LOAN_TYPE",
                    "Permission " + code + " (" + meta.loanType() + ") does not fit role loan type " + appliesTo));
            }
            DataScope effectiveScope = req.dataScope() == null ? DataScope.ALL : req.dataScope();
            if (!meta.scopeApplies() && effectiveScope != DataScope.ALL) {
                violations.add(new RuleViolation(
                    FIELD,
                    "SCOPE_NOT_APPLICABLE",
                    "Scope " + effectiveScope + " does not apply to permission " + code));
            }
        }

        for (String code : seen) {
            PermissionMeta meta = catalogue.get(code);
            if (meta != null && meta.parentCode() != null && !meta.parentCode().isBlank()) {
                if (!seen.contains(meta.parentCode())) {
                    violations.add(new RuleViolation(
                        FIELD,
                        "PERMISSION_PARENT_MISSING",
                        "Permission " + code + " requires parent permission " + meta.parentCode()));
                }
            }
        }
        return List.copyOf(violations);
    }
}

