package com.shreenidhi.microfin.core.identity;

import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.core.identity.domain.Role;
import com.shreenidhi.microfin.core.identity.domain.RoleRepository;
import com.shreenidhi.microfin.core.identity.domain.UserLogin;
import com.shreenidhi.microfin.core.identity.domain.UserLoginRepository;
import com.shreenidhi.microfin.core.identity.domain.UserRepository;
import com.shreenidhi.microfin.core.identity.domain.UserRoleRepository;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Guards against leaving the platform with zero active system administrators (T-24 rule 24).
 */
@Service
@RequiredArgsConstructor
public class AdminGuard {

    private final UserRoleRepository userRoleRepository;
    private final RoleRepository roleRepository;
    private final UserRepository userRepository;
    private final UserLoginRepository userLoginRepository;

    /** Acquires row-level write locks on all {@code user_role} links belonging to system roles. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void lockAdminLinks() {
        userRoleRepository.lockSystemRoleLinks();
    }

    /**
     * Returns {@code true} when saving user {@code userId} with {@code nextRoleIds} and active state
     * {@code nextActive} would leave zero active administrators ({@code id <> 1}, active user,
     * active login, active system role).
     */
    @Transactional
    public boolean leavesNoAdmin(Long userId, Set<Long> nextRoleIds, boolean nextActive) {
        if (!userRoleRepository.findOtherActiveAdminLinksForUpdate(userId).isEmpty()) {
            return false;
        }
        if (userId == null || userId.equals(SystemUser.ID) || !nextActive) {
            return true;
        }
        boolean loginActive = userRepository.findById(userId)
            .flatMap(u -> userLoginRepository.findForUpdateById(u.getLoginId()))
            .map(UserLogin::isActive)
            .orElse(false);
        if (!loginActive) {
            return true;
        }
        if (nextRoleIds == null || nextRoleIds.isEmpty()) {
            return true;
        }
        boolean hasActiveSystemRole = roleRepository.findAllByIdIn(nextRoleIds).stream()
            .anyMatch(r -> r.isSystemRole() && r.isActive());
        return !hasActiveSystemRole;
    }

    /** Returns {@code true} when no active administrator currently exists in the system. */
    @Transactional
    public boolean hasNoActiveAdmin() {
        return userRoleRepository.findActiveAdminLinksForUpdate().isEmpty();
    }
}

