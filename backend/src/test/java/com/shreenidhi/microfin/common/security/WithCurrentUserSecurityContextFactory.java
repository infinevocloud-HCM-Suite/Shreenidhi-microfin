package com.shreenidhi.microfin.common.security;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.test.context.support.WithSecurityContextFactory;

/** Builds a {@link SecurityContext} containing a {@link CurrentUser} for {@link WithCurrentUser}. */
public class WithCurrentUserSecurityContextFactory implements WithSecurityContextFactory<WithCurrentUser> {

    @Override
    public SecurityContext createSecurityContext(WithCurrentUser annotation) {
        Set<Long> branchIds = Arrays.stream(annotation.branches()).boxed().collect(Collectors.toSet());
        Set<String> actions = Set.of(annotation.actions());
        CurrentUser principal = new CurrentUser(
            annotation.id(),
            annotation.username(),
            annotation.displayName(),
            annotation.loanType(),
            branchIds,
            actions
        );
        var authorities = actions.stream().map(SimpleGrantedAuthority::new).toList();
        var auth = new UsernamePasswordAuthenticationToken(principal, "n/a", authorities);
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(auth);
        return context;
    }
}

