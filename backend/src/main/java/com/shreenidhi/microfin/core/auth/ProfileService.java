package com.shreenidhi.microfin.core.auth;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.common.text.Mask;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.auth.api.ProfileView;
import com.shreenidhi.microfin.core.auth.api.ProfileView.BranchRef;
import com.shreenidhi.microfin.core.auth.api.ProfileView.RoleRef;
import com.shreenidhi.microfin.core.identity.domain.User;
import com.shreenidhi.microfin.core.identity.domain.UserBranchRepository;
import com.shreenidhi.microfin.core.identity.domain.UserLogin;
import com.shreenidhi.microfin.core.identity.domain.UserLoginRepository;
import com.shreenidhi.microfin.core.identity.domain.UserRepository;
import com.shreenidhi.microfin.core.identity.domain.UserRoleRepository;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Read-only profile view service for the authenticated staff member (T-01 rule 17). */
@Service
@RequiredArgsConstructor
public class ProfileService {

    private final UserRepository userRepository;
    private final UserLoginRepository userLoginRepository;
    private final UserRoleRepository userRoleRepository;
    private final UserBranchRepository userBranchRepository;
    private final Workspaces workspaces;

    @Transactional(readOnly = true)
    public ProfileView me(CurrentUser currentUser) {
        User user = userRepository.findById(currentUser.userId())
            .orElseThrow(() -> new NotFoundException("User", currentUser.userId()));
        UserLogin login = userLoginRepository.findById(user.getLoginId())
            .orElseThrow(() -> new NotFoundException("UserLogin", user.getLoginId()));

        LoanType workspace = currentUser.loanType();
        List<LoanType> allowedWorkspaces = workspaces.of(user.getId());
        LoanType defaultWorkspace = workspaces.effectiveDefault(user.getId());
        List<RoleRef> roles = userRoleRepository.findActiveRolesByUserId(user.getId()).stream()
            .map(r -> new RoleRef(r.getCode(), r.getName(), r.getLoanType()))
            .toList();

        List<BranchRef> branches = workspace == null
            ? List.of()
            : userBranchRepository.findActiveBranches(
                user.getId(),
                Set.of(RoleLoanType.valueOf(workspace.name()), RoleLoanType.BOTH))
            .stream()
            .map(b -> new BranchRef(b.getId(), b.getCode(), b.getName()))
            .toList();

        OffsetDateTime lastLoginAt = login.getLastLoginAt() == null
            ? null
            : login.getLastLoginAt().atZone(AppTime.IST).toOffsetDateTime();

        return new ProfileView(
            user.getId(),
            login.getUsername(),
            user.getFirstName(),
            user.getLastName(),
            SessionService.formatDisplayName(user.getFirstName(), user.getLastName()),
            login.getEmail(),
            Mask.phone(login.getPhone()),
            user.getEmployeeCode(),
            user.getDesignation(),
            allowedWorkspaces,
            workspace,
            defaultWorkspace,
            user.getPreferredLanguage(),
            roles,
            branches,
            lastLoginAt
        );
    }
}
