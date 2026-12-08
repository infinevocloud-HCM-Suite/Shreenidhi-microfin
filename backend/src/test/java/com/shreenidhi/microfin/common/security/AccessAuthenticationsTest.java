package com.shreenidhi.microfin.common.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.shreenidhi.microfin.common.LoanType;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;

class AccessAuthenticationsTest {

    @Test
    void buildsAuthenticatedPrincipalWithExactAuthoritiesAndGrants() {
        AccessClaims claims = new AccessClaims(
            12L,
            LoanType.BUSINESS,
            Set.of(3L, 8L),
            Map.of("loan.view", DataScope.ALL, "collection.record", DataScope.OWN));

        Authentication auth = AccessAuthentications.from(claims, "asha.k", "Asha K");

        assertThat(auth.isAuthenticated()).isTrue();
        assertThat(auth.getAuthorities())
            .extracting(GrantedAuthority::getAuthority)
            .containsExactlyInAnyOrder("loan.view", "collection.record");
        assertThat(auth.getPrincipal()).isInstanceOf(CurrentUser.class);
        CurrentUser principal = (CurrentUser) auth.getPrincipal();
        assertThat(principal.userId()).isEqualTo(12L);
        assertThat(principal.username()).isEqualTo("asha.k");
        assertThat(principal.displayName()).isEqualTo("Asha K");
        assertThat(principal.loanType()).isEqualTo(LoanType.BUSINESS);
        assertThat(principal.branchIds()).containsExactlyInAnyOrder(3L, 8L);
        assertThat(principal.scopeOf("collection.record")).contains(DataScope.OWN);
    }
}

