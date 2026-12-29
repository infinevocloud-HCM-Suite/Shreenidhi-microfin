package com.shreenidhi.microfin.core.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.SupportedLanguage;
import com.shreenidhi.microfin.common.error.ForbiddenException;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.core.audit.AuditEvent;
import com.shreenidhi.microfin.core.audit.AuditLogService;
import com.shreenidhi.microfin.core.audit.domain.AuditAction;
import com.shreenidhi.microfin.core.auth.api.ProfileView;
import com.shreenidhi.microfin.core.identity.domain.User;
import com.shreenidhi.microfin.core.identity.domain.UserRepository;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** Unit tests for {@link LanguagePreferenceService} (T-49 U1–U3). */
class LanguagePreferenceServiceTest {

    private final UserRepository userRepository = mock(UserRepository.class);
    private final AuditLogService auditLogService = mock(AuditLogService.class);
    private final ProfileService profileService = mock(ProfileService.class);
    private final LanguagePreferenceService service =
        new LanguagePreferenceService(userRepository, auditLogService, profileService);

    private static CurrentUser caller() {
        return new CurrentUser(
            10L, "asha", "Asha", LoanType.BUSINESS, Set.of(1L),
            Map.of(AccountPermissions.ACCOUNT_LANGUAGE_CHANGE, DataScope.ALL));
    }

    private static ProfileView profileWith(SupportedLanguage lang) {
        return new ProfileView(
            10L, "asha", "Asha", null, "Asha", null, null, null, null,
            List.of(LoanType.BUSINESS), LoanType.BUSINESS, LoanType.BUSINESS,
            lang, List.of(), List.of(), null);
    }

    @Test
    void activeUserUpdatesLanguageAndWritesAudit() {
        User user = new User();
        user.setId(10L);
        user.setActive(true);
        user.setPreferredLanguage(SupportedLanguage.en);

        when(userRepository.lockById(10L)).thenReturn(Optional.of(user));
        when(profileService.me(any())).thenReturn(profileWith(SupportedLanguage.kn));

        ProfileView view = service.set(caller(), SupportedLanguage.kn);

        assertThat(view.preferredLanguage()).isEqualTo(SupportedLanguage.kn);
        assertThat(user.getPreferredLanguage()).isEqualTo(SupportedLanguage.kn);
        verify(userRepository).save(user);

        ArgumentCaptor<AuditEvent> eventCaptor = ArgumentCaptor.forClass(AuditEvent.class);
        verify(auditLogService).record(eventCaptor.capture());
        AuditEvent event = eventCaptor.getValue();
        assertThat(event.schema()).isEqualTo("sn_core");
        assertThat(event.table()).isEqualTo("users");
        assertThat(event.rowId()).isEqualTo(10L);
        assertThat(event.action()).isEqualTo(AuditAction.UPDATE);
        assertThat(event.before()).isEqualTo(Map.of("preferredLanguage", "en"));
        assertThat(event.after()).isEqualTo(Map.of("preferredLanguage", "kn"));
    }

    @Test
    void sameLanguageIsNoOpWithoutSaveOrAudit() {
        User user = new User();
        user.setId(10L);
        user.setActive(true);
        user.setPreferredLanguage(SupportedLanguage.en);

        when(userRepository.lockById(10L)).thenReturn(Optional.of(user));
        when(profileService.me(any())).thenReturn(profileWith(SupportedLanguage.en));

        ProfileView view = service.set(caller(), SupportedLanguage.en);

        assertThat(view.preferredLanguage()).isEqualTo(SupportedLanguage.en);
        verify(userRepository, never()).save(any());
        verify(auditLogService, never()).record(any());
    }

    @Test
    void inactiveUserThrowsForbidden() {
        User user = new User();
        user.setId(10L);
        user.setActive(false);

        when(userRepository.lockById(10L)).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> service.set(caller(), SupportedLanguage.kn))
            .isInstanceOf(ForbiddenException.class)
            .hasMessageContaining("inactive");
        verify(userRepository, never()).save(any());
        verify(auditLogService, never()).record(any());
    }
}
