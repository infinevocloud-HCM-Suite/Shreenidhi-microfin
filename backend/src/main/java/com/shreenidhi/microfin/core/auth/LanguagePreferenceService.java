package com.shreenidhi.microfin.core.auth;

import com.shreenidhi.microfin.common.SupportedLanguage;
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
 * Updates the caller's persisted preferred UI language ({@code sn_core.users.preferred_language}, T-49).
 */
@Service
@RequiredArgsConstructor
public class LanguagePreferenceService {

    private final UserRepository userRepository;
    private final AuditLogService auditLogService;
    private final ProfileService profileService;

    /**
     * Updates {@code users.preferred_language} for the authenticated user without modifying the current token.
     */
    @Transactional
    public ProfileView set(CurrentUser currentUser, SupportedLanguage language) {
        User user = userRepository.lockById(currentUser.userId())
            .orElseThrow(() -> new NotFoundException("User", currentUser.userId()));
        if (!user.isActive()) {
            throw new ForbiddenException("NO_ACCESS", "Account is inactive");
        }

        SupportedLanguage previous = user.getPreferredLanguage();
        if (Objects.equals(previous, language)) {
            return profileService.me(currentUser);
        }

        user.setPreferredLanguage(language);
        userRepository.save(user);

        auditLogService.record(new AuditEvent(
            "sn_core",
            "users",
            user.getId(),
            AuditAction.UPDATE,
            Collections.singletonMap("preferredLanguage", previous == null ? null : previous.name()),
            Collections.singletonMap("preferredLanguage", language.name()),
            "own preferred language"
        ));

        return profileService.me(currentUser);
    }
}
