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
import com.shreenidhi.microfin.core.identity.domain.UserRepository;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link SessionService#open(UserLogin, User)} (T-05 U5). */
class SessionServiceTest {

    private final UserRepository userRepository = mock(UserRepository.class);
    private final UserLoginRepository userLoginRepository = mock(UserLoginRepository.class);
    private final Workspaces workspaces = mock(Workspaces.class);
    private final GrantResolver grantResolver = mock(GrantResolver.class);
    private final AccessTokenCodec accessTokenCodec = mock(AccessTokenCodec.class);
    private SessionService service;

    @BeforeEach
    void setUp() {
        service = new SessionService(
            userRepository, userLoginRepository, workspaces, grantResolver, accessTokenCodec);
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
        when(accessTokenCodec.encode(eq(TokenStage.FULL), eq(7L), eq("asha.k"), eq("Asha K"), any()))
            .thenReturn(new IssuedToken("full-jwt", OffsetDateTime.now(ZoneOffset.UTC)));

        SessionView view = service.open(login, user);

        assertThat(view.workspace()).isEqualTo(LoanType.GROUP);
        assertThat(view.mustResetPassword()).isFalse();
        assertThat(view.user().defaultWorkspace()).isEqualTo(LoanType.GROUP);
        assertThat(view.user().workspaceRoles()).isEqualTo(roleMap);
        assertThat(view.user().branchIds()).containsExactly(3L);
        verify(grantResolver).resolve(7L, LoanType.GROUP);
        verify(accessTokenCodec).encode(eq(TokenStage.FULL), eq(7L), eq("asha.k"), eq("Asha K"), any());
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
        when(accessTokenCodec.encode(eq(TokenStage.WS), eq(7L), eq("asha.k"), eq("Asha K"), eq(null)))
            .thenReturn(new IssuedToken("ws-jwt", OffsetDateTime.now(ZoneOffset.UTC)));

        SessionView view = service.open(login, user);

        assertThat(view.workspace()).isNull();
        assertThat(view.mustResetPassword()).isFalse();
        assertThat(view.user().defaultWorkspace()).isNull();
        assertThat(view.user().workspaceRoles()).isEqualTo(roleMap);
        verifyNoInteractions(grantResolver);
        verify(accessTokenCodec).encode(eq(TokenStage.WS), eq(7L), eq("asha.k"), eq("Asha K"), eq(null));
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
        when(accessTokenCodec.encode(eq(TokenStage.PWD), eq(7L), eq("asha.k"), eq("Asha K"), eq(null)))
            .thenReturn(new IssuedToken("pwd-jwt", OffsetDateTime.now(ZoneOffset.UTC)));

        SessionView view = service.open(login, user);

        assertThat(view.workspace()).isNull();
        assertThat(view.mustResetPassword()).isTrue();
        assertThat(view.user().defaultWorkspace()).isNull();
        assertThat(view.user().workspaceRoles()).isEmpty();
        verifyNoInteractions(grantResolver);
        verify(accessTokenCodec).encode(eq(TokenStage.PWD), eq(7L), eq("asha.k"), eq("Asha K"), eq(null));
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
