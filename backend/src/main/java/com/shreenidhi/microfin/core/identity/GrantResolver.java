package com.shreenidhi.microfin.core.identity;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.core.identity.domain.RolePermissionRepository;
import com.shreenidhi.microfin.core.identity.domain.User;
import com.shreenidhi.microfin.core.identity.domain.UserBranchRepository;
import com.shreenidhi.microfin.core.identity.domain.UserRepository;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Resolves a staff user's effective permission grants (widest {@link DataScope} wins) and active workspace branches.
 * Called at login and workspace pick (T-01).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GrantResolver {

    private final UserRepository userRepository;
    private final RolePermissionRepository rolePermissionRepository;
    private final UserBranchRepository userBranchRepository;

    @Transactional(readOnly = true)
    public Grants resolve(Long userId, LoanType workspace) {
        if (workspace == null) {
            throw new IllegalArgumentException("workspace is required");
        }
        if (userId == null) {
            throw new IllegalArgumentException("userId is required");
        }
        User user = userRepository.findById(userId).orElse(null);
        if (user == null || !user.isActive()) {
            log.debug("Grant resolution empty (inactive or missing userId={})", userId);
            return new Grants(userId, workspace, Set.of(), Map.of());
        }

        Set<RoleLoanType> applicableLoanTypes = Set.of(
            RoleLoanType.valueOf(workspace.name()),
            RoleLoanType.BOTH);

        List<RolePermissionRepository.GrantRow> rows =
            rolePermissionRepository.findGrantRows(userId, applicableLoanTypes);
        Map<String, DataScope> resolved = new LinkedHashMap<>();
        for (RolePermissionRepository.GrantRow row : rows) {
            DataScope effective = row.isScopeApplies() ? row.getScope() : DataScope.ALL;
            resolved.merge(row.getCode(), effective, DataScope::widest);
        }

        Set<Long> branchIds = userBranchRepository.findActiveBranchIds(userId, applicableLoanTypes);
        log.debug("Resolved {} grants and {} branches for userId={} workspace={}",
            resolved.size(), branchIds.size(), userId, workspace);
        return new Grants(userId, workspace, Set.copyOf(branchIds), Collections.unmodifiableMap(resolved));
    }
}

