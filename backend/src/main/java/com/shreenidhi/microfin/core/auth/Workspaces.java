package com.shreenidhi.microfin.core.auth;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.core.identity.domain.User;
import com.shreenidhi.microfin.core.identity.domain.UserRepository;
import com.shreenidhi.microfin.core.identity.domain.UserRoleRepository;
import com.shreenidhi.microfin.core.identity.domain.UserRoleRepository.ActiveRoleRef;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Computes allowed workspaces, roles per workspace, and effective default workspace for a user (T-01, T-05).
 */
@Component
@RequiredArgsConstructor
public class Workspaces {

    private final UserRoleRepository userRoleRepository;
    private final UserRepository userRepository;

    /** Returns allowed workspaces for the user, always ordered {@code BUSINESS, GROUP}. */
    @Transactional(readOnly = true)
    public List<LoanType> of(Long userId) {
        return List.copyOf(rolesByWorkspace(userId).keySet());
    }

    /**
     * Returns sorted active role names grouped by allowed workspace ({@code BUSINESS}, {@code GROUP});
     * a {@code BOTH} role appears under both keys.
     */
    @Transactional(readOnly = true)
    public Map<LoanType, List<String>> rolesByWorkspace(Long userId) {
        if (userId == null) {
            return Map.of();
        }
        List<ActiveRoleRef> refs = userRoleRepository.findActiveRoleRefs(userId);
        List<String> business = new ArrayList<>();
        List<String> group = new ArrayList<>();
        for (ActiveRoleRef ref : refs) {
            RoleLoanType rlt = ref.getLoanType();
            if (rlt == RoleLoanType.BUSINESS) {
                business.add(ref.getName());
            } else if (rlt == RoleLoanType.GROUP) {
                group.add(ref.getName());
            } else if (rlt == RoleLoanType.BOTH) {
                business.add(ref.getName());
                group.add(ref.getName());
            }
        }
        Map<LoanType, List<String>> ordered = new LinkedHashMap<>(2);
        if (!business.isEmpty()) {
            ordered.put(LoanType.BUSINESS, business.stream().sorted().toList());
        }
        if (!group.isEmpty()) {
            ordered.put(LoanType.GROUP, group.stream().sorted().toList());
        }
        return Collections.unmodifiableMap(ordered);
    }

    /**
     * Returns the user's stored {@code default_workspace} only when they currently hold two workspaces
     * and the stored value fits; otherwise {@code null} (T-05 rule 7).
     */
    @Transactional(readOnly = true)
    public LoanType effectiveDefault(Long userId) {
        if (userId == null) {
            return null;
        }
        List<LoanType> allowed = of(userId);
        if (allowed.size() != 2) {
            return null;
        }
        return userRepository.findById(userId)
            .map(User::getDefaultWorkspace)
            .filter(allowed::contains)
            .orElse(null);
    }
}
