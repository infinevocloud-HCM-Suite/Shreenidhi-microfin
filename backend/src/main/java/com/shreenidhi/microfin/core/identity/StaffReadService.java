package com.shreenidhi.microfin.core.identity;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.core.identity.domain.Role;
import com.shreenidhi.microfin.core.identity.domain.RoleRepository;
import com.shreenidhi.microfin.core.identity.domain.User;
import com.shreenidhi.microfin.core.identity.domain.UserBranchRepository;
import com.shreenidhi.microfin.core.identity.domain.UserRepository;
import java.math.BigDecimal;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Read-only staff lookup service exposed to downstream modules such as {@code ledger}. */
@Service
@RequiredArgsConstructor
public class StaffReadService {

    private final UserRepository userRepository;
    private final UserBranchRepository userBranchRepository;
    private final RoleRepository roleRepository;

    @Transactional(readOnly = true)
    public List<BigDecimal> penaltyWaiveLimitsFor(Long userId, LoanType loanType, String permissionCode) {
        if (userId == null || loanType == null) {
            return List.of();
        }
        RoleLoanType workspaceType = loanType == LoanType.BUSINESS ? RoleLoanType.BUSINESS : RoleLoanType.GROUP;
        return roleRepository.findActiveByUserIdHoldingPermission(
                userId, permissionCode, List.of(RoleLoanType.BOTH, workspaceType))
            .stream()
            .map(Role::getPenaltyWaiveLimit)
            .toList();
    }

    @Transactional(readOnly = true)
    public boolean isActiveInBranch(Long userId, Long branchId) {
        if (userId == null || branchId == null || userId.equals(SystemUser.ID)) {
            return false;
        }
        return userRepository.findById(userId)
            .filter(User::isActive)
            .map(u -> userBranchRepository.existsByUserIdAndBranchIdIn(userId, List.of(branchId)))
            .orElse(false);
    }

    @Transactional(readOnly = true)
    public boolean holdsPermissionInBranch(Long userId, String permissionCode, Long branchId) {
        return holdsPermissionInBranch(userId, LoanType.BUSINESS, permissionCode, branchId);
    }

    @Transactional(readOnly = true)
    public boolean holdsPermissionInBranch(Long userId, LoanType loanType, String permissionCode, Long branchId) {
        if (loanType == null || !isActiveInBranch(userId, branchId) || permissionCode == null || permissionCode.isBlank()) {
            return false;
        }
        RoleLoanType workspaceType = loanType == LoanType.BUSINESS ? RoleLoanType.BUSINESS : RoleLoanType.GROUP;
        return !roleRepository.findActiveByUserIdHoldingPermission(
                userId, permissionCode, List.of(RoleLoanType.BOTH, workspaceType))
            .isEmpty();
    }

    @Transactional(readOnly = true)
    public List<StaffRef> activeHoldersInBranch(String permissionCode, Long branchId) {
        if (branchId == null || permissionCode == null || permissionCode.isBlank()) {
            return List.of();
        }
        return userRepository.findActiveHoldersInBranch(permissionCode, branchId, SystemUser.ID).stream()
            .map(u -> new StaffRef(u.getId(), formatDisplayName(u)))
            .toList();
    }

    @Transactional(readOnly = true)
    public List<StaffRef> activeHoldersInBranch(LoanType loanType, String permissionCode, Long branchId) {
        if (loanType == null || branchId == null || permissionCode == null || permissionCode.isBlank()) {
            return List.of();
        }
        RoleLoanType workspaceType = loanType == LoanType.BUSINESS ? RoleLoanType.BUSINESS : RoleLoanType.GROUP;
        return userRepository.findActiveHoldersInBranchForWorkspace(
                permissionCode, branchId, List.of(RoleLoanType.BOTH, workspaceType), SystemUser.ID)
            .stream()
            .map(u -> new StaffRef(u.getId(), formatDisplayName(u)))
            .toList();
    }

    @Transactional(readOnly = true)
    public Map<Long, String> displayNames(Collection<Long> userIds) {
        if (userIds == null || userIds.isEmpty()) {
            return Collections.emptyMap();
        }
        return userRepository.findAllById(userIds).stream()
            .collect(Collectors.toMap(User::getId, StaffReadService::formatDisplayName, (a, b) -> a));
    }

    @Transactional(readOnly = true)
    public List<String> activeAdminEmails() {
        return userRepository.findActiveAdminEmails(SystemUser.ID);
    }

    @Transactional(readOnly = true)
    public String preferredLanguageOf(Long userId) {
        if (userId == null) {
            return "en";
        }
        return userRepository.findById(userId)
            .map(User::getPreferredLanguage)
            .map(Enum::name)
            .orElse("en");
    }

    /** Lightweight staff reference exposed across module boundaries. */
    public record StaffRef(Long id, String displayName) {
    }

    private static String formatDisplayName(User user) {
        if (user.getLastName() == null || user.getLastName().isBlank()) {
            return user.getFirstName();
        }
        return user.getFirstName() + " " + user.getLastName();
    }
}
