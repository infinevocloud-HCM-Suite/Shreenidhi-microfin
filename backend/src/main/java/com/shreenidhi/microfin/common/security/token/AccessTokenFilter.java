package com.shreenidhi.microfin.common.security.token;

import com.shreenidhi.microfin.common.error.UnauthenticatedException;
import com.shreenidhi.microfin.common.security.AccessAuthentications;
import com.shreenidhi.microfin.common.security.AccessClaims;
import com.shreenidhi.microfin.common.security.AccessClaimsCodec;
import com.shreenidhi.microfin.common.security.ProblemAuthEntryPoint;
import com.shreenidhi.microfin.common.security.token.AccessTokenCodec.DecodedToken;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Set;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Authenticates requests carrying {@code Authorization: Bearer <jwt>} via {@link AccessTokenCodec}
 * and {@link AccessAuthentications#from} without hitting the database (T-01 rule 10).
 */
public class AccessTokenFilter extends OncePerRequestFilter {

    private static final String BEARER_PREFIX = "Bearer ";

    private final AccessTokenCodec tokenCodec;
    private final ProblemAuthEntryPoint authEntryPoint;

    public AccessTokenFilter(AccessTokenCodec tokenCodec, ProblemAuthEntryPoint authEntryPoint) {
        this.tokenCodec = tokenCodec;
        this.authEntryPoint = authEntryPoint;
    }

    @Override
    protected void doFilterInternal(
        HttpServletRequest request,
        HttpServletResponse response,
        FilterChain filterChain
    ) throws ServletException, IOException {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header == null || !header.startsWith(BEARER_PREFIX)) {
            filterChain.doFilter(request, response);
            return;
        }

        String rawToken = header.substring(BEARER_PREFIX.length()).trim();
        try {
            DecodedToken decoded = tokenCodec.decode(rawToken);
            AccessClaims claims = decoded.stage() == TokenStage.FULL
                ? AccessClaimsCodec.decode(decoded.claims())
                : new AccessClaims(decoded.userId(), null, Set.of(), ImplicitGrants.forStage(decoded.stage()));
            Authentication auth = AccessAuthentications.from(claims, decoded.username(), decoded.displayName());
            SecurityContext context = SecurityContextHolder.createEmptyContext();
            context.setAuthentication(auth);
            SecurityContextHolder.setContext(context);
        } catch (UnauthenticatedException ex) {
            SecurityContextHolder.clearContext();
            authEntryPoint.commence(
                request,
                response,
                new InsufficientAuthenticationException(ex.getMessage(), ex)
            );
            return;
        }

        filterChain.doFilter(request, response);
    }
}
