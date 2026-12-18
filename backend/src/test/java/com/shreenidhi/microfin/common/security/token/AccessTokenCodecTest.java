package com.shreenidhi.microfin.common.security.token;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.UnauthenticatedException;
import com.shreenidhi.microfin.common.security.AccessClaims;
import com.shreenidhi.microfin.common.security.AccessClaimsCodec;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.security.token.AccessTokenCodec.DecodedToken;
import com.shreenidhi.microfin.common.time.AppTime;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Base64;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link AccessTokenCodec} and {@link AccessTokenProperties} (T-01 U3). */
class AccessTokenCodecTest {

    private static String randomSecret(int bytes) {
        byte[] raw = new byte[bytes];
        new SecureRandom().nextBytes(raw);
        return Base64.getEncoder().encodeToString(raw);
    }

    private static AccessTokenProperties propsWithSecret(String secret) {
        AccessTokenProperties props = new AccessTokenProperties();
        props.setSecret(secret);
        return props;
    }

    @Test
    void encodesAndDecodesFullAndPwdTokensAndEnforcesExpiryAndSignature() {
        Instant t0 = Instant.parse("2026-12-05T04:00:00Z");
        AtomicReference<Instant> nowRef = new AtomicReference<>(t0);
        Clock mutableClock = new Clock() {
            @Override
            public ZoneId getZone() {
                return AppTime.IST;
            }

            @Override
            public Clock withZone(ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return nowRef.get();
            }
        };

        String secret = randomSecret(48);
        AccessTokenCodec codec = new AccessTokenCodec(propsWithSecret(secret), mutableClock);

        AccessClaims claims = new AccessClaims(7L, LoanType.BUSINESS, Set.of(3L, 5L), Map.of("home.view", DataScope.ALL));
        IssuedToken fullIssued = codec.encode(TokenStage.FULL, 7L, "asha.k", "Asha K", claims, "fam-123");
        assertThat(fullIssued.expiresAt().toInstant()).isEqualTo(t0.plusSeconds(15 * 60L));

        DecodedToken decodedFull = codec.decode(fullIssued.token());
        assertThat(decodedFull.stage()).isEqualTo(TokenStage.FULL);
        assertThat(decodedFull.userId()).isEqualTo(7L);
        assertThat(decodedFull.username()).isEqualTo("asha.k");
        assertThat(decodedFull.displayName()).isEqualTo("Asha K");
        assertThat(decodedFull.sid()).isEqualTo("fam-123");
        assertThat(AccessClaimsCodec.decode(decodedFull.claims())).isEqualTo(claims);

        IssuedToken pwdIssued = codec.encode(TokenStage.PWD, 7L, "asha.k", "Asha K", null, "ignored-sid");
        assertThat(pwdIssued.expiresAt().toInstant()).isEqualTo(t0.plusSeconds(15 * 60L));
        DecodedToken decodedPwd = codec.decode(pwdIssued.token());
        assertThat(decodedPwd.stage()).isEqualTo(TokenStage.PWD);
        assertThat(decodedPwd.sid()).isNull();
        assertThat(decodedPwd.claims()).doesNotContainKeys("ws", "br", "pm", AccessTokenCodec.CLAIM_SID);

        // Within 30s leeway still accepted; at +31s rejected with TokenExpiredException (TOKEN_EXPIRED)
        nowRef.set(pwdIssued.expiresAt().toInstant().plusSeconds(30));
        assertThat(codec.decode(pwdIssued.token()).userId()).isEqualTo(7L);

        nowRef.set(pwdIssued.expiresAt().toInstant().plusSeconds(31));
        assertThatThrownBy(() -> codec.decode(pwdIssued.token()))
            .isInstanceOf(TokenExpiredException.class)
            .satisfies(ex -> assertThat(((TokenExpiredException) ex).getCode()).isEqualTo("TOKEN_EXPIRED"));

        // Reset clock; test tampered payload, other key, and alg: none -> plain UnauthenticatedException
        nowRef.set(t0);
        String[] parts = fullIssued.token().split("\\.");
        String tamperedPayload = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("{\"uid\":999,\"st\":\"FULL\"}".getBytes(StandardCharsets.UTF_8));
        String tampered = parts[0] + "." + tamperedPayload + "." + parts[2];
        assertThatThrownBy(() -> codec.decode(tampered))
            .isInstanceOf(UnauthenticatedException.class)
            .isNotInstanceOf(TokenExpiredException.class)
            .satisfies(ex -> assertThat(((UnauthenticatedException) ex).getCode()).isEqualTo("UNAUTHENTICATED"));

        AccessTokenCodec otherCodec = new AccessTokenCodec(propsWithSecret(randomSecret(48)), mutableClock);
        assertThatThrownBy(() -> otherCodec.decode(fullIssued.token())).isInstanceOf(UnauthenticatedException.class);

        String algNoneHeader = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("{\"alg\":\"none\"}".getBytes(StandardCharsets.UTF_8));
        String algNoneJwt = algNoneHeader + "." + parts[1] + ".";
        assertThatThrownBy(() -> codec.decode(algNoneJwt)).isInstanceOf(UnauthenticatedException.class);
    }

    @Test
    void rejectsShortOrBlankSecretInProperties() {
        AccessTokenProperties shortProps = propsWithSecret(randomSecret(16));
        assertThatThrownBy(shortProps::validate)
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("app.auth.token.secret");

        AccessTokenProperties blankProps = propsWithSecret("");
        assertThatThrownBy(blankProps::validate)
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("app.auth.token.secret");

        AccessTokenProperties tooLong = propsWithSecret(randomSecret(48));
        tooLong.setAccessMinutes(120);
        assertThatThrownBy(tooLong::validate)
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("5 and 60");

        AccessTokenProperties tooShort = propsWithSecret(randomSecret(48));
        tooShort.setAccessMinutes(4);
        assertThatThrownBy(tooShort::validate)
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("5 and 60");
    }
}
