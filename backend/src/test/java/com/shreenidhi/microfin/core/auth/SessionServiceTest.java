package com.shreenidhi.microfin.core.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.security.token.AccessTokenCodec;
import com.shreenidhi.microfin.common.security.token.IssuedToken;
import com.shreenidhi.microfin.common.security.token.TokenStage;
import com.shreenidhi.microfin.core.auth.api.SessionView;
import com.shreenidhi.microfin.core.identity.GrantResolver;
import com.shreenidhi.microfin.core.identity.Grants;
import com.shreenidhi.microfin.core.identity.domain.User;
import com.shreenidhi.microfin.core.identity.domain.UserLogin;
import com.shreenidhi.microfin.core.identity.domain.UserLoginRepository;
import com.shreenidhi.microfin.core.identity.domain.RefreshTokenRepository;
import com.shreenidhi.microfin.core.identity.domain.UserRepository;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link SessionService#open(UserLogin, User, SessionContext)} (T-05 U5). */
class SessionServiceTest {

    private final UserRepository userRepository = mock(UserRepository.class);
    private final UserLoginRepository userLoginRepository = mock(UserLoginRepository.class);
    private final Workspaces workspaces = mock(Workspaces.class);
    private final GrantResolver grantResolver = mock(GrantResolver.class);
    private final AccessTokenCodec accessTokenCodec = mock(AccessTokenCodec.class);
    private final RefreshTokenRepository refreshTokenRepository = mock(RefreshTokenRepository.class);
    private final SessionStore sessionStore = mock(SessionStore.class);
    private final SessionSettings sessionSettings = mock(SessionSettings.class);
    private final SessionContext ctx = SessionContext.of(ClientKind.WEB, "test-agent", "127.0.0.1");
    private SessionService service;

    @BeforeEach
    void setUp() {
        service = new SessionService(
            userRepository, userLoginRepository, refreshTokenRepository, workspaces, grantResolver,
            accessTokenCodec, sessionStore, sessionSettings, Clock.systemUTC());
        when(sessionStore.start(any(), any(), any(), any(), any()))
            .thenReturn(new IssuedRefresh("fam-1", "refresh-1", OffsetDateTime.now(ZoneOffset.UTC)));
        when(sessionSettings.idleMinutes(any())).thenReturn(30);
    }

    @Test
    void twoWorkspacesWithEffectiveDefaultOpensFullSessionImmediately() {
        UserLogin login = login(false);
        User user = user();
        Map<LoanType, List<String>> roleMap = new LinkedHashMap<>();
        roleMap.put(LoanType.BUSINESS, List.of("Branch manager"));
        roleMap.put(LoanType.GROUP, List.of("Branch manager", "Field officer"));

        when(workspaces.rolesByWorkspace(7L)).thenReturn(roleMap);
        when(workspaces.effectiveDefault(7L)).thenReturn(LoanType.GROUP);
        when(grantResolver.resolve(7L, LoanType.GROUP))
            .thenReturn(new Grants(7L, LoanType.GROUP, Set.of(3L), Map.of("home.view", DataScope.BRANCH)));
        when(accessTokenCodec.encode(eq(TokenStage.FULL), eq(7L), eq("asha.k"), eq("Asha K"), any(), eq("fam-1")))
            .thenReturn(new IssuedToken("full-jwt", OffsetDateTime.now(ZoneOffset.UTC)));

        SessionView view = service.open(login, user, ctx);

        assertThat(view.workspace()).isEqualTo(LoanType.GROUP);
        assertThat(view.mustResetPassword()).isFalse();
        assertThat(view.user().defaultWorkspace()).isEqualTo(LoanType.GROUP);
        assertThat(view.user().workspaceRoles()).isEqualTo(roleMap);
        assertThat(view.user().branchIds()).containsExactly(3L);
        verify(grantResolver).resolve(7L, LoanType.GROUP);
        verify(accessTokenCodec).encode(eq(TokenStage.FULL), eq(7L), eq("asha.k"), eq("Asha K"), any(), eq("fam-1"));
        verify(sessionStore).start(eq(5L), eq(ClientKind.WEB), eq(LoanType.GROUP), any(), eq("127.0.0.1"));
    }

    @Test
    void twoWorkspacesWithoutDefaultOpensWorkspacePickStage() {
        UserLogin login = login(false);
        User user = user();
        Map<LoanType, List<String>> roleMap = new LinkedHashMap<>();
        roleMap.put(LoanType.BUSINESS, List.of("Branch manager"));
        roleMap.put(LoanType.GROUP, List.of("Branch manager"));

        when(workspaces.rolesByWorkspace(7L)).thenReturn(roleMap);
        when(workspaces.effectiveDefault(7L)).thenReturn(null);
        when(accessTokenCodec.encode(eq(TokenStage.WS), eq(7L), eq("asha.k"), eq("Asha K"), eq(null), eq("fam-1")))
            .thenReturn(new IssuedToken("ws-jwt", OffsetDateTime.now(ZoneOffset.UTC)));

        SessionView view = service.open(login, user, ctx);

        assertThat(view.workspace()).isNull();
        assertThat(view.mustResetPassword()).isFalse();
        assertThat(view.user().defaultWorkspace()).isNull();
        assertThat(view.user().workspaceRoles()).isEqualTo(roleMap);
        verifyNoInteractions(grantResolver);
        verify(accessTokenCodec).encode(eq(TokenStage.WS), eq(7L), eq("asha.k"), eq("Asha K"), eq(null), eq("fam-1"));
        verify(sessionStore).start(eq(5L), eq(ClientKind.WEB), eq(null), any(), eq("127.0.0.1"));
    }

    @Test
    void mustResetPasswordTakesPrecedenceOverDefaultWorkspace() {
        UserLogin login = login(true);
        User user = user();
        Map<LoanType, List<String>> roleMap = new LinkedHashMap<>();
        roleMap.put(LoanType.BUSINESS, List.of("Branch manager"));
        roleMap.put(LoanType.GROUP, List.of("Branch manager"));

        when(workspaces.rolesByWorkspace(7L)).thenReturn(roleMap);
        when(workspaces.effectiveDefault(7L)).thenReturn(LoanType.GROUP);
        when(accessTokenCodec.encode(eq(TokenStage.PWD), eq(7L), eq("asha.k"), eq("Asha K"), eq(null), eq(null)))
            .thenReturn(new IssuedToken("pwd-jwt", OffsetDateTime.now(ZoneOffset.UTC)));

        SessionView view = service.open(login, user, ctx);

        assertThat(view.workspace()).isNull();
        assertThat(view.mustResetPassword()).isTrue();
        assertThat(view.user().defaultWorkspace()).isNull();
        assertThat(view.user().workspaceRoles()).isEmpty();
        verifyNoInteractions(grantResolver);
        verify(accessTokenCodec).encode(eq(TokenStage.PWD), eq(7L), eq("asha.k"), eq("Asha K"), eq(null), eq(null));
        verifyNoInteractions(sessionStore);
    }

    private static UserLogin login(boolean mustReset) {
        UserLogin ul = new UserLogin();
        ul.setId(5L);
        ul.setUsername("asha.k");
        ul.setActive(true);
        ul.setMustResetPassword(mustReset);
        return ul;
    }

    private static User user() {
        User u = new User();
        u.setId(7L);
        u.setLoginId(5L);
        u.setFirstName("Asha");
        u.setLastName("K");
        u.setActive(true);
        return u;
    }
}
