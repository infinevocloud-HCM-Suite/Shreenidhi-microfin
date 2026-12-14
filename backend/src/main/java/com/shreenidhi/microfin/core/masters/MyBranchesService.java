package com.shreenidhi.microfin.core.masters;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.FieldValidationError;
import com.shreenidhi.microfin.common.error.FieldValidationException;
import com.shreenidhi.microfin.common.error.ForbiddenException;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.CurrentUsers;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.security.PermissionCatalogueScanner;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.core.masters.api.LocationOptions.BranchOption;
import com.shreenidhi.microfin.core.masters.domain.Branch;
import com.shreenidhi.microfin.core.masters.domain.BranchRepository;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Resolves branches visible to the authenticated user for filter dropdowns (T-25 rule 13). */
@Service
@RequiredArgsConstructor
public class MyBranchesService {

    private final BranchRepository branchRepository;

    /**
     * Lists active branches the caller may filter on for {@code permissionCode} (or {@code currentUser.branchIds()}
     * when {@code permissionCode} is null), sorted by name then code.
     */
    @Transactional(readOnly = true)
    public List<BranchOption> forPermission(String permissionCode) {
        CurrentUser currentUser = CurrentUsers.require();
        List<Branch> branches;

        if (permissionCode == null) {
            branches = activeInIds(currentUser.branchIds());
        } else {
            if (permissionCode.length() > PermissionCatalogueScanner.MAX_CODE_LENGTH
                || !PermissionCatalogueScanner.CODE_PATTERN.matcher(permissionCode).matches()) {
                throw new FieldValidationException(List.of(
                    new FieldValidationError("permission", "BAD_FORMAT", "Invalid permission code format")));
            }
            DataScope scope = currentUser.scopeOf(permissionCode)
                .orElseThrow(() -> new ForbiddenException("FORBIDDEN", "Missing required permission"));
            if (scope == DataScope.ALL) {
                LoanType workspace = currentUser.loanType();
                if (workspace == null) {
                    branches = List.of();
                } else {
                    Set<RoleLoanType> types = Set.of(
                        RoleLoanType.valueOf(workspace.name()), RoleLoanType.BOTH);
                    branches = branchRepository.findActiveForWorkspace(types);
                }
            } else {
                branches = activeInIds(currentUser.branchIds());
            }
        }

        return branches.stream()
            .sorted(Comparator.comparing(Branch::getName).thenComparing(Branch::getCode))
            .map(b -> new BranchOption(b.getId(), b.getCode(), b.getName(), b.getRegionId(), b.getLoanType()))
            .toList();
    }

    private List<Branch> activeInIds(Set<Long> branchIds) {
        if (branchIds == null || branchIds.isEmpty()) {
            return List.of();
        }
        return branchRepository.findActiveByIdIn(branchIds);
    }
}
