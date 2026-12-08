package com.shreenidhi.microfin.core.auth;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.core.identity.domain.UserRoleRepository;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Computes allowed workspaces from a user's active roles, always ordered {@code BUSINESS, GROUP}. */
@Component
@RequiredArgsConstructor
public class Workspaces {

    private final UserRoleRepository userRoleRepository;

    @Transactional(readOnly = true)
    public List<LoanType> of(Long userId) {
        if (userId == null) {
            return List.of();
        }
        List<RoleLoanType> roleLoanTypes = userRoleRepository.findActiveRoleLoanTypes(userId);
        Set<LoanType> allowed = EnumSet.noneOf(LoanType.class);
        for (RoleLoanType rlt : roleLoanTypes) {
            if (rlt == RoleLoanType.BUSINESS) {
                allowed.add(LoanType.BUSINESS);
            } else if (rlt == RoleLoanType.GROUP) {
                allowed.add(LoanType.GROUP);
            } else if (rlt == RoleLoanType.BOTH) {
                allowed.add(LoanType.BUSINESS);
                allowed.add(LoanType.GROUP);
            }
        }
        List<LoanType> ordered = new ArrayList<>(2);
        if (allowed.contains(LoanType.BUSINESS)) {
            ordered.add(LoanType.BUSINESS);
        }
        if (allowed.contains(LoanType.GROUP)) {
            ordered.add(LoanType.GROUP);
        }
        return List.copyOf(ordered);
    }
}
