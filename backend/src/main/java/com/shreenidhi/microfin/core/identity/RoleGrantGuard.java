package com.shreenidhi.microfin.core.identity;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.RuleViolation;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.core.identity.domain.Role;
import com.shreenidhi.microfin.core.identity.domain.RolePermissionRepository;
import com.shreenidhi.microfin.core.identity.domain.RolePermissionRepository.RoleGrantRow;
import com.shreenidhi.microfin.core.identity.domain.RoleRepository;
import com.shreenidhi.microfin.core.identity.domain.UserRoleRepository;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Prevents privilege escalation when editing roles or assigning roles to users (T-24 rule 22).
 */
@Service
@RequiredArgsConstructor
public class RoleGrantGuard {

    private final GrantResolver grantResolver;
    private final UserRoleRepository userRoleRepository;
    private final RolePermissionRepository rolePermissionRepository;
    private final RoleRepository roleRepository;

    /** Returns the widest union of the caller's grants across BUSINESS and GROUP workspaces. */
    @Transactional(readOnly = true)
    public Map<String, DataScope> fullGrantsOf(Long userId) {
        if (userId == null) {
            return Map.of();
        }
        Map<String, DataScope> union = new LinkedHashMap<>();
        Grants biz = grantResolver.resolve(userId, LoanType.BUSINESS);
        if (biz != null) {
            biz.grants().forEach((code, scope) -> union.merge(code, scope, DataScope::widest));
        }
        Grants grp = grantResolver.resolve(userId, LoanType.GROUP);
        if (grp != null) {
            grp.grants().forEach((code, scope) -> union.merge(code, scope, DataScope::widest));
        }
        return Collections.unmodifiableMap(union);
    }

    /** Ensures {@code callerId} holds every requested code with an equal or wider scope. */
    @Transactional(readOnly = true)
    public List<RuleViolation> checkCanGrant(Long callerId, Map<String, DataScope> wanted) {
        if (wanted == null || wanted.isEmpty() || isSystemAdmin(callerId)) {
            return List.of();
        }
        Map<String, DataScope> callerGrants = fullGrantsOf(callerId);
        List<RuleViolation> violations = new ArrayList<>();
        for (String code : wanted.keySet().stream().sorted().toList()) {
            DataScope reqScope = wanted.get(code) == null ? DataScope.ALL : wanted.get(code);
            DataScope heldScope = callerGrants.get(code);
            if (heldScope == null || DataScope.widest(heldScope, reqScope) != heldScope) {
                violations.add(new RuleViolation(
                    "grants",
                    "GRANT_EXCEEDS_OWN",
                    "Cannot grant permission " + code + " (" + reqScope + ") without holding an equal or wider grant"
                ));
            }
        }
        return List.copyOf(violations);
    }

    /** Ensures {@code callerId} holds every grant carried by every newly added role in {@code addedRoleIds}. */
    @Transactional(readOnly = true)
    public List<RuleViolation> checkCanGiveRoles(Long callerId, Set<Long> addedRoleIds) {
        if (addedRoleIds == null || addedRoleIds.isEmpty() || isSystemAdmin(callerId)) {
            return List.of();
        }
        Map<String, DataScope> callerGrants = fullGrantsOf(callerId);
        Map<Long, Role> rolesById = roleRepository.findAllByIdIn(addedRoleIds).stream()
            .collect(Collectors.toMap(Role::getId, r -> r));
        Map<Long, List<RoleGrantRow>> grantsByRole = rolePermissionRepository
            .findRoleGrantRowsByRoleIdIn(addedRoleIds).stream()
            .collect(Collectors.groupingBy(RoleGrantRow::getRoleId));

        List<RuleViolation> violations = new ArrayList<>();
        for (Long roleId : addedRoleIds.stream().sorted().toList()) {
            Role role = rolesById.get(roleId);
            if (role == null || !role.isActive()) {
                continue;
            }
            if (role.isSystemRole()) {
                violations.add(new RuleViolation(
                    "roleIds",
                    "ROLE_EXCEEDS_OWN",
                    "Role " + roleId + " exceeds your own permissions"
                ));
                continue;
            }
            List<RoleGrantRow> rows = grantsByRole.getOrDefault(roleId, List.of());
            for (RoleGrantRow row : rows) {
                DataScope required = row.isScopeApplies() ? row.getScope() : DataScope.ALL;
                DataScope held = callerGrants.get(row.getCode());
                if (held == null || DataScope.widest(held, required) != held) {
                    violations.add(new RuleViolation(
                        "roleIds",
                        "ROLE_EXCEEDS_OWN",
                        "Role " + roleId + " exceeds your own permissions"
                    ));
                    break;
                }
            }
        }
        return List.copyOf(violations);
    }

    private boolean isSystemAdmin(Long callerId) {
        if (callerId == null) {
            return false;
        }
        return userRoleRepository.findActiveRolesByUserId(callerId).stream().anyMatch(Role::isSystemRole);
    }
}

