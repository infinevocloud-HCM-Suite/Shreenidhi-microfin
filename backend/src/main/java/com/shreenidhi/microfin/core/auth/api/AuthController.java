package com.shreenidhi.microfin.core.auth.api;

import com.shreenidhi.microfin.common.error.ForbiddenException;
import com.shreenidhi.microfin.common.error.UnauthenticatedException;
import com.shreenidhi.microfin.common.security.CurrentUsers;
import com.shreenidhi.microfin.core.auth.AccountPermissions;
import com.shreenidhi.microfin.core.auth.DefaultWorkspaceService;
import com.shreenidhi.microfin.core.auth.LoginOutcome;
import com.shreenidhi.microfin.core.auth.LoginService;
import com.shreenidhi.microfin.core.auth.PasswordService;
import com.shreenidhi.microfin.core.auth.ProfileService;
import com.shreenidhi.microfin.core.auth.SessionService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Valid;
import jakarta.validation.Validator;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Authentication, workspace selection, own password change, and profile endpoints (T-01). */
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final LoginService loginService;
    private final SessionService sessionService;
    private final PasswordService passwordService;
    private final ProfileService profileService;
    private final DefaultWorkspaceService defaultWorkspaceService;
    private final Validator validator;

    @PostMapping("/login")
    public ResponseEntity<SessionView> login(
        @Valid @RequestBody LoginRequest request,
        HttpServletRequest httpRequest
    ) {
        LoginOutcome outcome = loginService.attempt(
            request.username(), request.password(), httpRequest.getRemoteAddr());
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

    @PreAuthorize("hasAuthority('" + AccountPermissions.ACCOUNT_WORKSPACE_PICK + "')")
    @PostMapping("/workspace")
    public ResponseEntity<SessionView> workspace(@RequestBody WorkspacePickRequest request) {
        validate(request);
        SessionView view = sessionService.pick(CurrentUsers.require().userId(), request.choice());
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

    @PreAuthorize("hasAuthority('" + AccountPermissions.ACCOUNT_PASSWORD_CHANGE + "')")
    @PostMapping("/password")
    public ResponseEntity<SessionView> password(
        @RequestBody ChangePasswordRequest request,
        HttpServletRequest httpRequest
    ) {
        validate(request);
        SessionView view = passwordService.changeOwn(
            CurrentUsers.require(),
            request.currentPassword(),
            request.newPassword(),
            httpRequest.getRemoteAddr()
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
    public ResponseEntity<Void> logout(HttpServletRequest httpRequest) {
        loginService.logout(CurrentUsers.require(), httpRequest.getRemoteAddr());
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    private <T> void validate(T body) {
        Set<ConstraintViolation<T>> violations = validator.validate(body);
        if (!violations.isEmpty()) {
            throw new ConstraintViolationException(violations);
        }
    }
}
