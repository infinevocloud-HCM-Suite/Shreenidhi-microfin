package com.shreenidhi.microfin.core.auth.api;

import com.shreenidhi.microfin.common.error.ConflictException;
import com.shreenidhi.microfin.common.error.ForbiddenException;
import com.shreenidhi.microfin.common.error.UnauthenticatedException;
import com.shreenidhi.microfin.common.security.CurrentUsers;
import com.shreenidhi.microfin.core.auth.AccountPermissions;
import com.shreenidhi.microfin.core.auth.ClientKind;
import com.shreenidhi.microfin.core.auth.DefaultWorkspaceService;
import com.shreenidhi.microfin.core.auth.ForgotPasswordService;
import com.shreenidhi.microfin.core.auth.LanguagePreferenceService;
import com.shreenidhi.microfin.core.auth.LoginOutcome;
import com.shreenidhi.microfin.core.auth.LoginService;
import com.shreenidhi.microfin.core.auth.LogoutService;
import com.shreenidhi.microfin.core.auth.PasswordService;
import com.shreenidhi.microfin.core.auth.ProfileService;
import com.shreenidhi.microfin.core.auth.RefreshOutcome;
import com.shreenidhi.microfin.core.auth.RefreshService;
import com.shreenidhi.microfin.core.auth.SessionContext;
import com.shreenidhi.microfin.core.auth.SessionService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Valid;
import jakarta.validation.Validator;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Authentication, token refresh, workspace selection, password change, logout, and profile endpoints. */
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private static final String HEADER_CLIENT = "X-Client";

    private final LoginService loginService;
    private final RefreshService refreshService;
    private final LogoutService logoutService;
    private final SessionService sessionService;
    private final PasswordService passwordService;
    private final ForgotPasswordService forgotPasswordService;
    private final ProfileService profileService;
    private final DefaultWorkspaceService defaultWorkspaceService;
    private final LanguagePreferenceService languagePreferenceService;
    private final Validator validator;

    @PostMapping("/login")
    public ResponseEntity<SessionView> login(
        @Valid @RequestBody LoginRequest request,
        HttpServletRequest httpRequest
    ) {
        LoginOutcome outcome = loginService.attempt(
            request.username(), request.password(), sessionContextOf(httpRequest));
        return switch (outcome) {
            case LoginOutcome.Success s -> ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(s.session());
            case LoginOutcome.BadCredentials ignored ->
                throw new UnauthenticatedException("BAD_CREDENTIALS", "Invalid username or password");
            case LoginOutcome.Locked ignored ->
                throw new UnauthenticatedException("ACCOUNT_LOCKED", "Account is locked");
            case LoginOutcome.NoAccess ignored ->
                throw new ForbiddenException("NO_ACCESS", "No active role assigned");
        };
    }

    @PostMapping("/refresh")
    public ResponseEntity<SessionView> refresh(
        @Valid @RequestBody RefreshRequest request,
        HttpServletRequest httpRequest
    ) {
        RefreshOutcome outcome = refreshService.refresh(request.refreshToken(), httpRequest.getRemoteAddr());
        return switch (outcome) {
            case RefreshOutcome.Success s -> ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(s.session());
            case RefreshOutcome.Expired ignored ->
                throw new UnauthenticatedException("SESSION_EXPIRED", "Your session has ended. Please log in again.");
            case RefreshOutcome.Revoked ignored ->
                throw new UnauthenticatedException("SESSION_REVOKED", "Your session was ended. Please log in again.");
            case RefreshOutcome.Race ignored ->
                throw new ConflictException("REFRESH_RACE", "Refresh already completed by another request");
        };
    }

    @PreAuthorize("hasAuthority('" + AccountPermissions.ACCOUNT_WORKSPACE_PICK + "')")
    @PostMapping("/workspace")
    public ResponseEntity<SessionView> workspace(
        @RequestBody WorkspacePickRequest request,
        HttpServletRequest httpRequest,
        Authentication authentication
    ) {
        validate(request);
        SessionView view = sessionService.pick(
            CurrentUsers.require().userId(),
            request.choice(),
            extractSid(authentication),
            sessionContextOf(httpRequest)
        );
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(view);
    }

    @PreAuthorize("hasAuthority('" + AccountPermissions.ACCOUNT_WORKSPACE_PICK + "')")
    @PutMapping("/default-workspace")
    public ResponseEntity<ProfileView> defaultWorkspace(@RequestBody(required = false) DefaultWorkspaceRequest request) {
        if (request != null) {
            validate(request);
        }
        ProfileView view = defaultWorkspaceService.set(
            CurrentUsers.require(),
            request == null ? null : request.choice()
        );
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(view);
    }

    @PreAuthorize("hasAuthority('" + AccountPermissions.ACCOUNT_LANGUAGE_CHANGE + "')")
    @PutMapping("/language")
    public ResponseEntity<ProfileView> language(@RequestBody LanguagePreferenceRequest request) {
        validate(request);
        ProfileView view = languagePreferenceService.set(CurrentUsers.require(), request.language());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(view);
    }

    @PreAuthorize("hasAuthority('" + AccountPermissions.ACCOUNT_PASSWORD_CHANGE + "')")
    @PostMapping("/password")
    public ResponseEntity<SessionView> password(
        @RequestBody ChangePasswordRequest request,
        HttpServletRequest httpRequest,
        Authentication authentication
    ) {
        validate(request);
        SessionView view = passwordService.changeOwn(
            CurrentUsers.require(),
            extractSid(authentication),
            request.currentPassword(),
            request.newPassword(),
            sessionContextOf(httpRequest)
        );
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(view);
    }

    @PreAuthorize("hasAuthority('" + AccountPermissions.ACCOUNT_VIEW + "')")
    @GetMapping("/me")
    public ResponseEntity<ProfileView> me() {
        ProfileView view = profileService.me(CurrentUsers.require());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(view);
    }

    @PreAuthorize("hasAuthority('" + AccountPermissions.ACCOUNT_LOGOUT + "')")
    @PostMapping("/logout")
    public ResponseEntity<Void> logout(HttpServletRequest httpRequest, Authentication authentication) {
        logoutService.logout(CurrentUsers.require(), extractSid(authentication), httpRequest.getRemoteAddr());
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @PostMapping("/forgot-password")
    public ResponseEntity<ForgotPasswordResponse> forgotPassword(
        @Valid @RequestBody ForgotPasswordRequest request,
        HttpServletRequest httpRequest
    ) {
        forgotPasswordService.requestReset(request.email(), httpRequest.getRemoteAddr());
        return ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .body(new ForgotPasswordResponse(true));
    }

    @PostMapping("/reset-password")
    public ResponseEntity<Void> resetPassword(
        @Valid @RequestBody ResetPasswordRequest request,
        HttpServletRequest httpRequest
    ) {
        forgotPasswordService.completeReset(request.token(), request.newPassword(), httpRequest.getRemoteAddr());
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    private static SessionContext sessionContextOf(HttpServletRequest httpRequest) {
        return SessionContext.of(
            ClientKind.from(httpRequest.getHeader(HEADER_CLIENT)),
            httpRequest.getHeader(HttpHeaders.USER_AGENT),
            httpRequest.getRemoteAddr()
        );
    }

    private static String extractSid(Authentication authentication) {
        return authentication != null && authentication.getDetails() instanceof String sid ? sid : null;
    }

    private <T> void validate(T body) {
        Set<ConstraintViolation<T>> violations = validator.validate(body);
        if (!violations.isEmpty()) {
            throw new ConstraintViolationException(violations);
        }
    }
}
