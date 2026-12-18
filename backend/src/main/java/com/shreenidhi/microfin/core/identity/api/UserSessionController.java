package com.shreenidhi.microfin.core.identity.api;

import com.shreenidhi.microfin.core.auth.SessionAdminService;
import com.shreenidhi.microfin.core.identity.CorePermissions;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Administrator endpoints for listing and terminating active user sessions (T-04 rule 13). */
@RestController
@RequestMapping("/api/users/{id}/sessions")
@RequiredArgsConstructor
public class UserSessionController {

    private final SessionAdminService sessionAdminService;

    @PreAuthorize("hasAuthority('" + CorePermissions.USER_SESSION_VIEW + "')")
    @GetMapping
    public List<SessionInfo> list(@PathVariable Long id) {
        return sessionAdminService.list(id);
    }

    @PreAuthorize("hasAuthority('" + CorePermissions.USER_SESSION_END + "')")
    @DeleteMapping("/{sessionId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void endOne(@PathVariable Long id, @PathVariable String sessionId, HttpServletRequest httpRequest) {
        sessionAdminService.endOne(id, sessionId, httpRequest.getRemoteAddr());
    }

    @PreAuthorize("hasAuthority('" + CorePermissions.USER_SESSION_END + "')")
    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void endAll(@PathVariable Long id, HttpServletRequest httpRequest) {
        sessionAdminService.endAll(id, httpRequest.getRemoteAddr());
    }
}
