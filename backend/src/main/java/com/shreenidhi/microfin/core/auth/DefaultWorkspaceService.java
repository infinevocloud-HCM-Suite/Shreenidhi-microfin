package com.shreenidhi.microfin.core.auth;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ForbiddenException;
import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.core.audit.AuditEvent;
import com.shreenidhi.microfin.core.audit.AuditLogService;
import com.shreenidhi.microfin.core.audit.domain.AuditAction;
import com.shreenidhi.microfin.core.auth.api.ProfileView;
import com.shreenidhi.microfin.core.identity.domain.User;
import com.shreenidhi.microfin.core.identity.domain.UserRepository;
import java.util.Collections;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Sets or clears the caller's optional default starting workspace preference (T-05 rule 9).
 */
@Service
@RequiredArgsConstructor
public class DefaultWorkspaceService {

    private final UserRepository userRepository;
    private final Workspaces workspaces;
    private final AuditLogService auditLogService;
    private final ProfileService profileService;

    /**
     * Updates {@code users.default_workspace} for the authenticated user without modifying the current token.
     */
    @Transactional
    public ProfileView set(CurrentUser currentUser, LoanType choice) {
        User user = userRepository.lockById(currentUser.userId())
            .orElseThrow(() -> new NotFoundException("User", currentUser.userId()));
        if (!user.isActive()) {
            throw new ForbiddenException("NO_ACCESS", "Account is inactive");
        }

        if (choice != null && !workspaces.of(user.getId()).contains(choice)) {
            throw new ForbiddenException("WORKSPACE_NOT_ALLOWED", "Workspace is not allowed for your roles");
        }

        LoanType previous = user.getDefaultWorkspace();
        if (Objects.equals(previous, choice)) {
            return profileService.me(currentUser);
        }

        user.setDefaultWorkspace(choice);
        userRepository.save(user);

        auditLogService.record(new AuditEvent(
            "sn_core",
            "users",
            user.getId(),
            AuditAction.UPDATE,
            Collections.singletonMap("defaultWorkspace", previous == null ? null : previous.name()),
            Collections.singletonMap("defaultWorkspace", choice == null ? null : choice.name()),
            "own default workspace"
        ));

        return profileService.me(currentUser);
    }
}
