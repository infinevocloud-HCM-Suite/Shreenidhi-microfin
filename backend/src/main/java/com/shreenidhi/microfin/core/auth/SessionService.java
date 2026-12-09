package com.shreenidhi.microfin.core.auth;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ForbiddenException;
import com.shreenidhi.microfin.common.security.AccessClaims;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.common.security.token.AccessTokenCodec;
import com.shreenidhi.microfin.common.security.token.ImplicitGrants;
import com.shreenidhi.microfin.common.security.token.IssuedToken;
import com.shreenidhi.microfin.common.security.token.TokenStage;
import com.shreenidhi.microfin.core.auth.api.SessionView;
import com.shreenidhi.microfin.core.auth.api.SessionView.SessionUser;
import com.shreenidhi.microfin.core.identity.GrantResolver;
import com.shreenidhi.microfin.core.identity.Grants;
import com.shreenidhi.microfin.core.identity.domain.User;
import com.shreenidhi.microfin.core.identity.domain.UserLogin;
import com.shreenidhi.microfin.core.identity.domain.UserLoginRepository;
import com.shreenidhi.microfin.core.identity.domain.UserRepository;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Opens staged sessions (PWD / WS / FULL) and resolves workspace picks via {@link GrantResolver}. */
@Service
@RequiredArgsConstructor
public class SessionService {

    private final UserRepository userRepository;
    private final UserLoginRepository userLoginRepository;
    private final Workspaces workspaces;
    private final GrantResolver grantResolver;
    private final AccessTokenCodec accessTokenCodec;

    @Transactional(readOnly = true)
    public SessionView open(Long userId) {
        User user = userRepository.findById(userId)
            .filter(User::isActive)
            .orElseThrow(() -> new ForbiddenException("NO_ACCESS", "Account is inactive"));
        UserLogin login = userLoginRepository.findById(user.getLoginId())
            .filter(ul -> ul.isActive() && !ul.getId().equals(SystemUser.ID))
            .orElseThrow(() -> new ForbiddenException("NO_ACCESS", "Login is inactive"));
        return open(login, user);
    }

    @Transactional(readOnly = true)
    public SessionView open(UserLogin login, User user) {
        // Spec order: must_reset_password first (PWD stage), then workspace count and effective default.
        String displayName = formatDisplayName(user.getFirstName(), user.getLastName());
        Map<LoanType, List<String>> roleMap = workspaces.rolesByWorkspace(user.getId());
        List<LoanType> allowed = List.copyOf(roleMap.keySet());
        if (login.isMustResetPassword()) {
            IssuedToken token = accessTokenCodec.encode(
                TokenStage.PWD, user.getId(), login.getUsername(), displayName, null);
            List<String> actions = ImplicitGrants.PWD_CODES.stream().sorted().toList();
            return new SessionView(
                token.token(),
                token.expiresAt(),
                new SessionUser(user.getId(), login.getUsername(), displayName, allowed, List.of(), null, Map.of()),
                null,
                actions,
                true
            );
        }
        if (allowed.isEmpty()) {
            throw new ForbiddenException("NO_ACCESS", "No active role assigned");
        }
        if (allowed.size() == 1) {
            return issueFull(login, user, allowed, allowed.getFirst(), null, roleMap);
        }
        LoanType defaultWorkspace = workspaces.effectiveDefault(user.getId());
        if (defaultWorkspace != null) {
            return issueFull(login, user, allowed, defaultWorkspace, defaultWorkspace, roleMap);
        }
        IssuedToken token = accessTokenCodec.encode(
            TokenStage.WS, user.getId(), login.getUsername(), displayName, null);
        List<String> actions = ImplicitGrants.ALL_CODES.stream().sorted().toList();
        return new SessionView(
            token.token(),
            token.expiresAt(),
            new SessionUser(user.getId(), login.getUsername(), displayName, allowed, List.of(), null, roleMap),
            null,
            actions,
            false
        );
    }

    @Transactional(readOnly = true)
    public SessionView pick(Long userId, LoanType choice) {
        User user = userRepository.findById(userId)
            .filter(User::isActive)
            .orElseThrow(() -> new ForbiddenException("NO_ACCESS", "Account is inactive"));
        UserLogin login = userLoginRepository.findById(user.getLoginId())
            .filter(ul -> ul.isActive() && !ul.getId().equals(SystemUser.ID))
            .orElseThrow(() -> new ForbiddenException("NO_ACCESS", "Login is inactive"));
        Map<LoanType, List<String>> roleMap = workspaces.rolesByWorkspace(user.getId());
        List<LoanType> allowed = List.copyOf(roleMap.keySet());
        if (allowed.isEmpty()) {
            throw new ForbiddenException("NO_ACCESS", "No active role assigned");
        }
        if (choice == null || !allowed.contains(choice)) {
            throw new ForbiddenException("WORKSPACE_NOT_ALLOWED", "Workspace is not allowed for your roles");
        }
        LoanType defaultWorkspace = allowed.size() == 2 ? workspaces.effectiveDefault(user.getId()) : null;
        return issueFull(login, user, allowed, choice, defaultWorkspace, roleMap);
    }

    private SessionView issueFull(
        UserLogin login,
        User user,
        List<LoanType> allowed,
        LoanType workspace,
        LoanType defaultWorkspace,
        Map<LoanType, List<String>> workspaceRoles
    ) {
        String displayName = formatDisplayName(user.getFirstName(), user.getLastName());
        Grants resolved = grantResolver.resolve(user.getId(), workspace);
        Map<String, DataScope> combinedGrants = new LinkedHashMap<>(resolved.grants());
        combinedGrants.putAll(ImplicitGrants.forStage(TokenStage.FULL));

        AccessClaims claims = new AccessClaims(user.getId(), workspace, resolved.branchIds(), combinedGrants);
        IssuedToken token = accessTokenCodec.encode(
            TokenStage.FULL, user.getId(), login.getUsername(), displayName, claims);

        List<String> actions = combinedGrants.keySet().stream().sorted().toList();
        List<Long> branchIds = resolved.branchIds().stream().sorted().toList();
        return new SessionView(
            token.token(),
            token.expiresAt(),
            new SessionUser(
                user.getId(),
                login.getUsername(),
                displayName,
                allowed,
                branchIds,
                defaultWorkspace,
                workspaceRoles
            ),
            workspace,
            actions,
            false
        );
    }

    static String formatDisplayName(String firstName, String lastName) {
        String first = firstName == null ? "" : firstName.trim();
        String last = lastName == null ? "" : lastName.trim();
        if (last.isEmpty()) {
            return first;
        }
        if (first.isEmpty()) {
            return last;
        }
        return first + " " + last;
    }
}
