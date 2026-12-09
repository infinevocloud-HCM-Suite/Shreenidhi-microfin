package com.shreenidhi.microfin.common.security.token;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import com.shreenidhi.microfin.common.error.UnauthenticatedException;
import com.shreenidhi.microfin.common.security.AccessClaims;
import com.shreenidhi.microfin.common.security.AccessClaimsCodec;
import com.shreenidhi.microfin.common.time.AppTime;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;
import javax.crypto.SecretKey;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtValidationException;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Component;

/** Signs and verifies HS256 JWT access tokens via Nimbus with injected {@link Clock} and 30-second leeway. */
@Component
@EnableConfigurationProperties(AccessTokenProperties.class)
public class AccessTokenCodec {

    public static final String CLAIM_STAGE = "st";
    public static final String CLAIM_USERNAME = "un";
    public static final String CLAIM_DISPLAY_NAME = "dn";
    public static final String CLAIM_SID = "sid";
    public static final long PWD_TOKEN_MINUTES = 15L;
    public static final Duration CLOCK_LEEWAY = Duration.ofSeconds(30);
    private static final String ERROR_TOKEN_EXPIRED = "token_expired";

    private final AccessTokenProperties properties;
    private final Clock clock;
    private final NimbusJwtEncoder encoder;
    private final NimbusJwtDecoder decoder;

    public AccessTokenCodec(AccessTokenProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
        SecretKey key = properties.decodedSecretKey();
        this.encoder = new NimbusJwtEncoder(new ImmutableSecret<>(key));
        this.decoder = NimbusJwtDecoder.withSecretKey(key)
            .macAlgorithm(MacAlgorithm.HS256)
            .build();
        this.decoder.setJwtValidator(jwt -> validateTimestampsAndIssuer(jwt));
    }

    public IssuedToken encode(
        TokenStage stage,
        Long userId,
        String username,
        String displayName,
        AccessClaims full
    ) {
        return encode(stage, userId, username, displayName, full, null);
    }

    public IssuedToken encode(
        TokenStage stage,
        Long userId,
        String username,
        String displayName,
        AccessClaims full,
        String sid
    ) {
        if (stage == null || userId == null || username == null || displayName == null) {
            throw new IllegalArgumentException("stage, userId, username, and displayName are required");
        }
        if (stage == TokenStage.FULL && full == null) {
            throw new IllegalArgumentException("AccessClaims are required for FULL stage tokens");
        }

        Instant now = AppTime.instant(clock);
        long minutes = stage == TokenStage.PWD ? PWD_TOKEN_MINUTES : properties.getAccessMinutes();
        Instant exp = now.plus(Duration.ofMinutes(minutes));

        JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
            .issuer(properties.getIssuer())
            .issuedAt(now)
            .expiresAt(exp)
            .id(UUID.randomUUID().toString())
            .claim(CLAIM_STAGE, stage.name())
            .claim(CLAIM_USERNAME, username)
            .claim(CLAIM_DISPLAY_NAME, displayName);

        if (stage != TokenStage.PWD && sid != null && !sid.isBlank()) {
            claims.claim(CLAIM_SID, sid);
        }

        if (stage == TokenStage.FULL) {
            AccessClaimsCodec.encode(full).forEach(claims::claim);
        } else {
            claims.claim(AccessClaimsCodec.CLAIM_USER_ID, userId);
        }

        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        String token = encoder.encode(JwtEncoderParameters.from(header, claims.build())).getTokenValue();
        return new IssuedToken(token, OffsetDateTime.ofInstant(exp, AppTime.IST));
    }

    public DecodedToken decode(String rawJwt) {
        if (rawJwt == null || rawJwt.isBlank()) {
            throw new UnauthenticatedException("Missing access token");
        }
        Jwt jwt;
        try {
            jwt = decoder.decode(rawJwt);
        } catch (JwtValidationException ex) {
            boolean expired = ex.getErrors().stream()
                .anyMatch(err -> ERROR_TOKEN_EXPIRED.equals(err.getErrorCode()));
            if (expired) {
                throw new TokenExpiredException("Access token expired");
            }
            throw new UnauthenticatedException("Invalid access token");
        } catch (JwtException ex) {
            throw new UnauthenticatedException("Invalid access token");
        }

        TokenStage stage = parseStage(jwt.getClaimAsString(CLAIM_STAGE));
        Long userId = parseUserId(jwt.getClaim(AccessClaimsCodec.CLAIM_USER_ID));
        String username = jwt.getClaimAsString(CLAIM_USERNAME);
        if (username == null || username.isBlank()) {
            throw new UnauthenticatedException("Missing username claim");
        }
        String displayName = jwt.getClaimAsString(CLAIM_DISPLAY_NAME);
        if (displayName == null) {
            throw new UnauthenticatedException("Missing display name claim");
        }
        String sid = jwt.getClaimAsString(CLAIM_SID);
        return new DecodedToken(stage, userId, username, displayName, sid, jwt.getIssuedAt(), jwt.getClaims());
    }

    private OAuth2TokenValidatorResult validateTimestampsAndIssuer(Jwt jwt) {
        String iss = jwt.getClaimAsString("iss");
        if (!properties.getIssuer().equals(iss)) {
            return OAuth2TokenValidatorResult.failure(
                new OAuth2Error("invalid_token", "Invalid token issuer", null));
        }
        Instant exp = jwt.getExpiresAt();
        Instant now = AppTime.instant(clock);
        if (exp == null || now.isAfter(exp.plus(CLOCK_LEEWAY))) {
            return OAuth2TokenValidatorResult.failure(
                new OAuth2Error(ERROR_TOKEN_EXPIRED, "Token expired", null));
        }
        Instant nbf = jwt.getNotBefore();
        if (nbf != null && now.plus(CLOCK_LEEWAY).isBefore(nbf)) {
            return OAuth2TokenValidatorResult.failure(
                new OAuth2Error("invalid_token", "Token not yet valid", null));
        }
        return OAuth2TokenValidatorResult.success();
    }

    private static TokenStage parseStage(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new UnauthenticatedException("Missing token stage claim");
        }
        try {
            return TokenStage.valueOf(raw);
        } catch (IllegalArgumentException ex) {
            throw new UnauthenticatedException("Unknown token stage claim");
        }
    }

    private static Long parseUserId(Object value) {
        if (value instanceof Integer i) {
            return i.longValue();
        }
        if (value instanceof Long l) {
            return l;
        }
        if (value instanceof Number n && (n instanceof Byte || n instanceof Short)) {
            return n.longValue();
        }
        throw new UnauthenticatedException("Invalid or missing user claim");
    }

    /** Verified JWT claims unpacked from an access token. */
    public record DecodedToken(
        TokenStage stage,
        Long userId,
        String username,
        String displayName,
        String sid,
        Instant issuedAt,
        Map<String, Object> claims
    ) {
    }
}
