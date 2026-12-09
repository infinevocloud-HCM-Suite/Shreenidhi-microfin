package com.shreenidhi.microfin.core.identity.api;

import com.shreenidhi.microfin.common.security.CurrentUsers;
import com.shreenidhi.microfin.core.auth.PasswordService;
import com.shreenidhi.microfin.core.identity.CorePermissions;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Administrator password reset endpoint (T-01 rule 15). */
@RestController
@RequestMapping("/api/users")
@RequiredArgsConstructor
public class UserPasswordController {

    private final PasswordService passwordService;

    @PreAuthorize("hasAuthority('" + CorePermissions.USER_PASSWORD_RESET + "')")
    @PostMapping("/{id}/password-reset")
    public ResponseEntity<TemporaryPasswordView> resetPassword(
        @PathVariable Long id,
        HttpServletRequest httpRequest
    ) {
        String temp = passwordService.adminReset(id, CurrentUsers.require(), httpRequest.getRemoteAddr());
        return ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .body(new TemporaryPasswordView(temp));
    }
}
