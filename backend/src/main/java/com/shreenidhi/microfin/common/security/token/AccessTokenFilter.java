package com.shreenidhi.microfin.common.security.token;

import com.shreenidhi.microfin.common.error.UnauthenticatedException;
import com.shreenidhi.microfin.common.security.AccessAuthentications;
import com.shreenidhi.microfin.common.security.AccessClaims;
import com.shreenidhi.microfin.common.security.AccessClaimsCodec;
import com.shreenidhi.microfin.common.security.ProblemAuthEntryPoint;
import com.shreenidhi.microfin.common.security.PublicEndpoints;
import com.shreenidhi.microfin.common.security.token.AccessTokenCodec.DecodedToken;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Set;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AbstractAuthenticationToken;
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
    private final SessionGuard sessionGuard;

    public AccessTokenFilter(AccessTokenCodec tokenCodec, ProblemAuthEntryPoint authEntryPoint) {
        this(tokenCodec, authEntryPoint, null);
    }

    public AccessTokenFilter(
        AccessTokenCodec tokenCodec,
        ProblemAuthEntryPoint authEntryPoint,
        SessionGuard sessionGuard
    ) {
        this.tokenCodec = tokenCodec;
        this.authEntryPoint = authEntryPoint;
        this.sessionGuard = sessionGuard;
    }

    /**
     * Also authenticate the ASYNC dispatch that writes a {@code StreamingResponseBody} (T-25 file view),
     * so authorization holds on that dispatch without a {@code permitAll} (T-25 spec assumption 5).
     */
    @Override
    protected boolean shouldNotFilterAsyncDispatch() {
        return false;
    }

    @Override
    protected void doFilterInternal(
        HttpServletRequest request,
        HttpServletResponse response,
        FilterChain filterChain
    ) throws ServletException, IOException {
        if (HttpMethod.POST.matches(request.getMethod())
            && PublicEndpoints.PATHS.contains(request.getRequestURI())) {
            // Rule 18: public auth endpoints (login, refresh) ignore any Bearer header.
            filterChain.doFilter(request, response);
            return;
        }
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header == null || !header.startsWith(BEARER_PREFIX)) {
            filterChain.doFilter(request, response);
            return;
        }

        String rawToken = header.substring(BEARER_PREFIX.length()).trim();
        try {
            DecodedToken decoded = tokenCodec.decode(rawToken);
            long iatSeconds = decoded.issuedAt() == null ? 0L : decoded.issuedAt().getEpochSecond();
            if (sessionGuard != null && !sessionGuard.accepts(decoded.userId(), iatSeconds)) {
                throw new UnauthenticatedException("SESSION_REVOKED", "Session has been ended");
            }
            AccessClaims claims = decoded.stage() == TokenStage.FULL
                ? AccessClaimsCodec.decode(decoded.claims())
                : new AccessClaims(decoded.userId(), null, Set.of(), ImplicitGrants.forStage(decoded.stage()));
            Authentication auth = AccessAuthentications.from(claims, decoded.username(), decoded.displayName());
            if (auth instanceof AbstractAuthenticationToken tokenAuth && decoded.sid() != null) {
                tokenAuth.setDetails(decoded.sid());
            }
            SecurityContext context = SecurityContextHolder.createEmptyContext();
            context.setAuthentication(auth);
            SecurityContextHolder.setContext(context);
        } catch (UnauthenticatedException ex) {
            SecurityContextHolder.clearContext();
            if (isAsyncDispatch(request) && response.isCommitted()) {
                // The token expired or the session ended while a file was streaming: the bytes are already
                // sent, so a 401 body cannot be written any more. The request passed authentication when it began.
                return;
            }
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
