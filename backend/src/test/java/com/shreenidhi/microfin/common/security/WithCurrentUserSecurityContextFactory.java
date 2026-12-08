package com.shreenidhi.microfin.common.security;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.test.context.support.WithSecurityContextFactory;

/** Builds a {@link SecurityContext} via {@link AccessAuthentications#from} for {@link WithCurrentUser}. */
public class WithCurrentUserSecurityContextFactory implements WithSecurityContextFactory<WithCurrentUser> {

    @Override
    public SecurityContext createSecurityContext(WithCurrentUser annotation) {
        Set<Long> branchIds = Arrays.stream(annotation.branches()).boxed().collect(Collectors.toSet());
        Map<String, DataScope> grants = new LinkedHashMap<>();
        for (String action : annotation.actions()) {
            grants.put(action, DataScope.ALL);
        }
        for (String entry : annotation.scopes()) {
            int eq = entry.indexOf('=');
            if (eq <= 0 || eq == entry.length() - 1) {
                throw new IllegalArgumentException("Invalid @WithCurrentUser scope entry: " + entry);
            }
            String code = entry.substring(0, eq).trim();
            DataScope scope = DataScope.valueOf(entry.substring(eq + 1).trim());
            grants.put(code, scope);
        }

        AccessClaims claims = new AccessClaims(annotation.id(), annotation.loanType(), branchIds, grants);
        Authentication auth = AccessAuthentications.from(claims, annotation.username(), annotation.displayName());
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(auth);
        return context;
    }
}
