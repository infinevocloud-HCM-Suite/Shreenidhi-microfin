package com.shreenidhi.microfin.core.auth;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ForbiddenException;
import com.shreenidhi.microfin.common.error.UnauthenticatedException;
import com.shreenidhi.microfin.common.security.AccessClaims;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.common.security.token.AccessTokenCodec;
import com.shreenidhi.microfin.common.security.token.ImplicitGrants;
import com.shreenidhi.microfin.common.security.token.IssuedToken;
import com.shreenidhi.microfin.common.security.token.TokenStage;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.auth.api.SessionView;
import com.shreenidhi.microfin.core.auth.api.SessionView.SessionUser;
import com.shreenidhi.microfin.core.identity.GrantResolver;
import com.shreenidhi.microfin.core.identity.Grants;
import com.shreenidhi.microfin.core.identity.domain.RefreshToken;
import com.shreenidhi.microfin.core.identity.domain.RefreshTokenRepository;
import com.shreenidhi.microfin.core.identity.domain.User;
import com.shreenidhi.microfin.core.identity.domain.UserLogin;
import com.shreenidhi.microfin.core.identity.domain.UserLoginRepository;
import com.shreenidhi.microfin.core.identity.domain.UserRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Opens, rotates, and refreshes staged sessions (PWD / WS / FULL) via {@link GrantResolver} and {@link SessionStore}. */
@Service
@RequiredArgsConstructor
public class SessionService {

    private final UserRepository userRepository;
    private final UserLoginRepository userLoginRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final Workspaces workspaces;
    private final GrantResolver grantResolver;
    private final AccessTokenCodec accessTokenCodec;
    private final SessionStore sessionStore;
    private final SessionSettings sessionSettings;
    private final Clock clock;

    @Transactional
    public SessionView open(UserLogin login, User user, SessionContext ctx) {
        // Spec order (T-05 §8): must_reset_password first (PWD stage), then workspace count and effective default.
        String displayName = formatDisplayName(user.getFirstName(), user.getLastName());
        Map<LoanType, List<String>> roleMap = workspaces.rolesByWorkspace(user.getId());
        List<LoanType> allowed = List.copyOf(roleMap.keySet());
        if (login.isMustResetPassword()) {
            IssuedToken token = accessTokenCodec.encode(
                TokenStage.PWD, user.getId(), login.getUsername(), displayName, null, null);
            List<String> actions = ImplicitGrants.PWD_CODES.stream().sorted().toList();
            return new SessionView(
                token.token(),
                token.expiresAt(),
                null,
                null,
                0,
                new SessionUser(user.getId(), login.getUsername(), displayName, allowed, List.of(), null, user.getPreferredLanguage(), Map.of()),
                null,
                actions,
                true
            );
        }
        if (allowed.isEmpty()) {
            throw new ForbiddenException("NO_ACCESS", "No active role assigned");
        }
        if (allowed.size() == 1) {
            return issueFull(login, user, allowed, allowed.getFirst(), null, roleMap, ctx);
        }
        LoanType defaultWorkspace = workspaces.effectiveDefault(user.getId());
        if (defaultWorkspace != null) {
            return issueFull(login, user, allowed, defaultWorkspace, defaultWorkspace, roleMap, ctx);
        }

        IssuedRefresh issued = issueOrRotate(login.getId(), null, ctx);
        IssuedToken token = accessTokenCodec.encode(
            TokenStage.WS, user.getId(), login.getUsername(), displayName, null, issued.familyId());
        List<String> actions = ImplicitGrants.WS_CODES.stream().sorted().toList();
        return new SessionView(
            token.token(),
            token.expiresAt(),
            issued.value(),
            issued.expiresAt(),
            sessionSettings.idleMinutes(ctx.clientKind()),
            new SessionUser(user.getId(), login.getUsername(), displayName, allowed, List.of(), null, user.getPreferredLanguage(), roleMap),
            null,
            actions,
            false
        );
    }

    @Transactional
    public SessionView pick(Long userId, LoanType choice, String sid, SessionContext baseCtx) {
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

        SessionContext ctx = resolveContextWithCurrent(login.getId(), sid, baseCtx);
        // T-05 rule 10: picking never writes default_workspace; it is only reported.
        LoanType defaultWorkspace = workspaces.effectiveDefault(user.getId());
        return issueFull(login, user, allowed, choice, defaultWorkspace, roleMap, ctx);
    }

    /** Called by {@link RefreshService} after row locking and validity checks have passed (T-04 rule 6.7). */
    @Transactional
    public SessionView refreshSession(UserLogin login, User user, RefreshToken current, String ip) {
        Map<LoanType, List<String>> roleMap = workspaces.rolesByWorkspace(user.getId());
        List<LoanType> allowed = List.copyOf(roleMap.keySet());
        if (allowed.isEmpty()) {
            throw new UnauthenticatedException("SESSION_REVOKED", "No active role assigned");
        }
        SessionContext ctx = new SessionContext(current.getClientKind(), current.getDevice(), ip, current);
        if (current.getWorkspace() == null) {
            return open(login, user, ctx);
        }
        // T-05 rule 8: a refresh keeps the stored workspace and does not consult the default.
        LoanType defaultWorkspace = workspaces.effectiveDefault(user.getId());
        return issueFull(login, user, allowed, current.getWorkspace(), defaultWorkspace, roleMap, ctx);
    }

    private SessionContext resolveContextWithCurrent(Long loginId, String sid, SessionContext baseCtx) {
        if (baseCtx.current() != null || sid == null || sid.isBlank()) {
            return baseCtx;
        }
        LocalDateTime now = AppTime.now(clock);
        RefreshToken current = refreshTokenRepository.findLiveByFamily(sid, now).stream()
            .filter(rt -> loginId.equals(rt.getLoginId()))
            .findFirst()
            .orElseThrow(() -> new UnauthenticatedException("SESSION_REVOKED", "Session has been ended"));
        return new SessionContext(current.getClientKind(), current.getDevice(), baseCtx.ip(), current);
    }

    private SessionView issueFull(
        UserLogin login,
        User user,
        List<LoanType> allowed,
        LoanType workspace,
        LoanType defaultWorkspace,
        Map<LoanType, List<String>> workspaceRoles,
        SessionContext ctx
    ) {
        String displayName = formatDisplayName(user.getFirstName(), user.getLastName());
        Grants resolved = grantResolver.resolve(user.getId(), workspace);
        Map<String, DataScope> combinedGrants = new LinkedHashMap<>(resolved.grants());
        combinedGrants.putAll(ImplicitGrants.forStage(TokenStage.FULL));

        IssuedRefresh issued = issueOrRotate(login.getId(), workspace, ctx);

        AccessClaims claims = new AccessClaims(user.getId(), workspace, resolved.branchIds(), combinedGrants);
        IssuedToken token = accessTokenCodec.encode(
            TokenStage.FULL, user.getId(), login.getUsername(), displayName, claims, issued.familyId());

        List<String> actions = combinedGrants.keySet().stream().sorted().toList();
        List<Long> branchIds = resolved.branchIds().stream().sorted().toList();
        return new SessionView(
            token.token(),
            token.expiresAt(),
            issued.value(),
            issued.expiresAt(),
            sessionSettings.idleMinutes(ctx.clientKind()),
            new SessionUser(
                user.getId(),
                login.getUsername(),
                displayName,
                allowed,
                branchIds,
                defaultWorkspace,
                user.getPreferredLanguage(),
                workspaceRoles
            ),
            workspace,
            actions,
            false
        );
    }

    private IssuedRefresh issueOrRotate(Long loginId, LoanType workspace, SessionContext ctx) {
        if (ctx.current() != null) {
            return sessionStore.rotate(ctx.current(), workspace, ctx.ip());
        }
        return sessionStore.start(loginId, ctx.clientKind(), workspace, ctx.device(), ctx.ip());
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
