package com.shreenidhi.microfin.common.security;

import java.util.List;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

/** Single factory turning decoded {@link AccessClaims} into a Spring Security {@link Authentication}. */
public final class AccessAuthentications {

    private AccessAuthentications() {
    }

    public static Authentication from(AccessClaims claims, String username, String displayName) {
        if (claims == null) {
            throw new IllegalArgumentException("AccessClaims is required");
        }
        CurrentUser principal = new CurrentUser(
            claims.userId(),
            username,
            displayName,
            claims.workspace(),
            claims.branchIds(),
            claims.grants()
        );
        List<SimpleGrantedAuthority> authorities = claims.grants().keySet().stream()
            .sorted()
            .map(SimpleGrantedAuthority::new)
            .toList();
        return new UsernamePasswordAuthenticationToken(principal, "n/a", authorities);
    }
}

