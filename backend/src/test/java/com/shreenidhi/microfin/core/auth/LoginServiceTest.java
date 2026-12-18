package com.shreenidhi.microfin.core.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.identity.domain.LoginEvent;
import com.shreenidhi.microfin.core.identity.domain.User;
import com.shreenidhi.microfin.core.identity.domain.UserLogin;
import com.shreenidhi.microfin.core.identity.domain.UserLoginRepository;
import com.shreenidhi.microfin.core.identity.domain.UserRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

/** Unit tests for {@link LoginService} lockout and timing-equalized unknown-id behavior (T-01 U7). */
class LoginServiceTest {

    private static final String DUMMY_HASH = "$2a$04$dummyhashvalue";

    private final UserLoginRepository userLoginRepository = mock(UserLoginRepository.class);
    private final UserRepository userRepository = mock(UserRepository.class);
    private final Workspaces workspaces = mock(Workspaces.class);
    private final SessionService sessionService = mock(SessionService.class);
    private final SessionStore sessionStore = mock(SessionStore.class);
    private final LoginAuditWriter loginAuditWriter = mock(LoginAuditWriter.class);
    private final PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-05T04:00:00Z"), AppTime.IST);
    private final TransactionTemplate txTemplate = new TransactionTemplate() {
        @Override
        public <T> T execute(TransactionCallback<T> action) {
            return action.doInTransaction(mock(TransactionStatus.class));
        }
    };

    private LoginService service;

    @BeforeEach
    void setUp() {
        service = new LoginService(
            userLoginRepository,
            userRepository,
            workspaces,
            sessionService,
            sessionStore,
            loginAuditWriter,
            passwordEncoder,
            DUMMY_HASH,
            new AuthProperties(),
            clock,
            txTemplate
        );
    }

    @Test
    void unknownIdRunsDummyHashAndWritesLoginFail() {
        when(userLoginRepository.findForLoginByUsername("nobody")).thenReturn(Optional.empty());

        LoginOutcome outcome = service.attempt("nobody", "secret", "127.0.0.1");
        assertThat(outcome).isInstanceOf(LoginOutcome.BadCredentials.class);
        verify(passwordEncoder).matches("secret", DUMMY_HASH);
        verifyNoMoreInteractions(passwordEncoder);
        verify(loginAuditWriter).write(null, "nobody", LoginEvent.LOGIN_FAIL, "127.0.0.1");
    }

    @Test
    void locksOnFifthFailureAndLeavesCounterUnchangedWhileLocked() {
        UserLogin login = new UserLogin();
        login.setId(10L);
        login.setUsername("asha.k");
        login.setPasswordHash("real-hash");
        login.setActive(true);
        login.setFailedAttempts(3);

        User user = new User();
        user.setId(20L);
        user.setLoginId(10L);
        user.setActive(true);

        when(userLoginRepository.findForLoginByUsername("asha.k")).thenReturn(Optional.of(login));
        when(userRepository.findByLoginId(10L)).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("wrong", "real-hash")).thenReturn(false);

        // 4th failure
        assertThat(service.attempt("asha.k", "wrong", "10.0.0.1")).isInstanceOf(LoginOutcome.BadCredentials.class);
        assertThat(login.getFailedAttempts()).isEqualTo(4);
        assertThat(login.getLockedUntil()).isNull();

        // 5th failure -> locked for 15 min, counter reset to 0
        assertThat(service.attempt("asha.k", "wrong", "10.0.0.1")).isInstanceOf(LoginOutcome.Locked.class);
        assertThat(login.getFailedAttempts()).isZero();
        assertThat(login.getLockedUntil()).isEqualTo(AppTime.now(clock).plusMinutes(15));
        verify(loginAuditWriter).write(10L, "asha.k", LoginEvent.LOCKED, "10.0.0.1");

        // While locked -> dummy hash, no counter change
        when(passwordEncoder.matches(any(), eq(DUMMY_HASH))).thenReturn(false);
        assertThat(service.attempt("asha.k", "right-pass", "10.0.0.1")).isInstanceOf(LoginOutcome.Locked.class);
        assertThat(login.getFailedAttempts()).isZero();
        verify(passwordEncoder).matches("right-pass", DUMMY_HASH);

        // Locked AND disabled -> still returns Locked (spec §8 step 3 before step 4)
        login.setActive(false);
        assertThat(service.attempt("asha.k", "right-pass", "10.0.0.1")).isInstanceOf(LoginOutcome.Locked.class);
    }
}
