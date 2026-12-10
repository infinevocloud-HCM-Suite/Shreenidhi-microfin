package com.shreenidhi.microfin.core.identity;

import com.shreenidhi.microfin.common.error.RuleViolation;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.core.identity.domain.Permission;
import com.shreenidhi.microfin.core.identity.domain.PermissionRepository;
import com.shreenidhi.microfin.core.identity.domain.Role;
import com.shreenidhi.microfin.core.identity.domain.RolePermissionRepository;
import com.shreenidhi.microfin.core.identity.domain.RolePermissionRepository.PermissionLoanTypeRow;
import com.shreenidhi.microfin.core.identity.domain.RoleRepository;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Pure domain rules for matching role loan types with permission loan types (T-05 rules 1–2).
 */
@Service
@RequiredArgsConstructor
public class RoleRules {

    private final PermissionRepository permissionRepository;
    private final RoleRepository roleRepository;
    private final RolePermissionRepository rolePermissionRepository;

    /** Returns true when a role of {@code role} loan type may hold a permission of {@code permission} loan type. */
    public static boolean fits(RoleLoanType role, RoleLoanType permission) {
        if (role == null || permission == null) {
            return false;
        }
        return switch (role) {
            case BOTH -> true;
            case BUSINESS -> permission == RoleLoanType.BUSINESS || permission == RoleLoanType.BOTH;
            case GROUP -> permission == RoleLoanType.GROUP || permission == RoleLoanType.BOTH;
        };
    }

    /** Checks a set of permission codes against the target role loan type, returning violations sorted by code. */
    @Transactional(readOnly = true)
    public List<RuleViolation> checkGrants(RoleLoanType role, Set<String> codes) {
        Objects.requireNonNull(role, "role must not be null");
        if (codes == null || codes.isEmpty()) {
            return List.of();
        }
        Map<String, RoleLoanType> byCode = new HashMap<>();
        for (Permission permission : permissionRepository.findAllByCodeIn(codes)) {
            byCode.put(permission.getCode(), permission.getLoanType());
        }
        List<RuleViolation> violations = new ArrayList<>();
        for (String code : codes.stream().sorted().toList()) {
            RoleLoanType permLoanType = byCode.get(code);
            if (permLoanType == null) {
                violations.add(new RuleViolation(
                    "permissionCodes",
                    "PERMISSION_UNKNOWN",
                    "Unknown permission code: " + code
                ));
            } else if (!fits(role, permLoanType)) {
                violations.add(new RuleViolation(
                    "permissionCodes",
                    "PERMISSION_LOAN_TYPE",
                    "Permission " + code + " (" + permLoanType + ") does not fit role loan type " + role
                ));
            }
        }
        return List.copyOf(violations);
    }

    /** Refuses changing a system role's loan type or narrowing a role while it holds incompatible permissions. */
    @Transactional(readOnly = true)
    public List<RuleViolation> checkLoanTypeChange(Long roleId, RoleLoanType next) {
        Objects.requireNonNull(next, "next loan type must not be null");
        Role role = roleRepository.findById(roleId)
            .orElseThrow(() -> new IllegalArgumentException("Role not found: " + roleId));
        if (role.isSystemRole() && next != role.getLoanType()) {
            return List.of(new RuleViolation(
                "loanType",
                "SYSTEM_ROLE_LOCKED",
                "System role loan type cannot be changed: " + role.getCode()
            ));
        }
        List<PermissionLoanTypeRow> held = rolePermissionRepository.findPermissionLoanTypes(roleId).stream()
            .sorted(Comparator.comparing(PermissionLoanTypeRow::getCode))
            .toList();
        List<RuleViolation> violations = new ArrayList<>();
        for (PermissionLoanTypeRow row : held) {
            if (!fits(next, row.getLoanType())) {
                violations.add(new RuleViolation(
                    "permissionCodes",
                    "PERMISSION_LOAN_TYPE",
                    "Permission " + row.getCode() + " (" + row.getLoanType() + ") does not fit role loan type " + next
                ));
            }
        }
        return List.copyOf(violations);
    }
}
