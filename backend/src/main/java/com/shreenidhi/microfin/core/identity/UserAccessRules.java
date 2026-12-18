package com.shreenidhi.microfin.core.identity;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.RuleViolation;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.core.identity.domain.Role;
import com.shreenidhi.microfin.core.identity.domain.RoleRepository;
import com.shreenidhi.microfin.core.masters.domain.Branch;
import com.shreenidhi.microfin.core.masters.domain.BranchRepository;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Pure domain rules checking that an active user's assigned roles and branches fit together (T-05 rule 4).
 */
@Service
@RequiredArgsConstructor
public class UserAccessRules {

    private final RoleRepository roleRepository;
    private final BranchRepository branchRepository;

    /** Checks role and branch assignments; returns violations in rule order (empty means valid). */
    @Transactional(readOnly = true)
    public List<RuleViolation> check(Set<Long> roleIds, Set<Long> branchIds) {
        Set<Long> safeRoleIds = roleIds == null ? Set.of() : roleIds;
        Set<Long> safeBranchIds = branchIds == null ? Set.of() : branchIds;

        List<RuleViolation> violations = new ArrayList<>();
        Map<Long, Role> rolesById = new HashMap<>();
        if (!safeRoleIds.isEmpty()) {
            for (Role role : roleRepository.findAllByIdIn(safeRoleIds)) {
                rolesById.put(role.getId(), role);
            }
        }

        EnumSet<LoanType> workspaces = EnumSet.noneOf(LoanType.class);
        for (Long roleId : safeRoleIds.stream().sorted().toList()) {
            Role role = rolesById.get(roleId);
            if (role == null || !role.isActive()) {
                violations.add(new RuleViolation(
                    "roleIds",
                    "ROLE_INACTIVE",
                    "Role is missing or inactive: " + roleId
                ));
            } else {
                addWorkspaces(role.getLoanType(), workspaces);
            }
        }

        if (workspaces.isEmpty()) {
            violations.add(new RuleViolation(
                "roleIds",
                "NO_ROLE",
                "At least one active role is required"
            ));
            return List.copyOf(violations);
        }

        Map<Long, Branch> branchesById = new HashMap<>();
        if (!safeBranchIds.isEmpty()) {
            for (Branch branch : branchRepository.findAllByIdIn(safeBranchIds)) {
                branchesById.put(branch.getId(), branch);
            }
        }

        for (Long branchId : safeBranchIds.stream().sorted().toList()) {
            Branch branch = branchesById.get(branchId);
            if (branch == null || !branch.isActive() || !branchFitsWorkspaces(branch.getLoanType(), workspaces)) {
                violations.add(new RuleViolation(
                    "branchIds",
                    "BRANCH_OUTSIDE_WORKSPACES",
                    "Branch is missing, inactive, or outside assigned workspaces: " + branchId
                ));
            }
        }
        return List.copyOf(violations);
    }

    private static void addWorkspaces(RoleLoanType roleLoanType, EnumSet<LoanType> target) {
        if (roleLoanType == RoleLoanType.BUSINESS) {
            target.add(LoanType.BUSINESS);
        } else if (roleLoanType == RoleLoanType.GROUP) {
            target.add(LoanType.GROUP);
        } else if (roleLoanType == RoleLoanType.BOTH) {
            target.add(LoanType.BUSINESS);
            target.add(LoanType.GROUP);
        }
    }

    private static boolean branchFitsWorkspaces(RoleLoanType branchLoanType, EnumSet<LoanType> workspaces) {
        if (branchLoanType == RoleLoanType.BOTH) {
            return true;
        }
        if (branchLoanType == RoleLoanType.BUSINESS) {
            return workspaces.contains(LoanType.BUSINESS);
        }
        if (branchLoanType == RoleLoanType.GROUP) {
            return workspaces.contains(LoanType.GROUP);
        }
        return false;
    }
}
