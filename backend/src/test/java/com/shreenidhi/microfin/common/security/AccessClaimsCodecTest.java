package com.shreenidhi.microfin.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.UnauthenticatedException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class AccessClaimsCodecTest {

    @Test
    void encodeDecodeRoundTripsAndAcceptsIntegerUid() {
        AccessClaims original = new AccessClaims(
            7L,
            LoanType.BUSINESS,
            Set.of(3L, 5L),
            Map.of("permission.view", DataScope.ALL, "loan.view", DataScope.BRANCH));

        Map<String, Object> encoded = AccessClaimsCodec.encode(original);
        assertThat(AccessClaimsCodec.decode(encoded)).isEqualTo(original);

        Map<String, Object> withIntegerIds = Map.of(
            "uid", 7,
            "ws", "GROUP",
            "br", List.of(1, 2),
            "pm", Map.of("unknown.removed_code", "O"));
        AccessClaims decoded = AccessClaimsCodec.decode(withIntegerIds);
        assertThat(decoded.userId()).isEqualTo(7L);
        assertThat(decoded.workspace()).isEqualTo(LoanType.GROUP);
        assertThat(decoded.branchIds()).containsExactlyInAnyOrder(1L, 2L);
        assertThat(decoded.grants()).containsEntry("unknown.removed_code", DataScope.OWN);
    }

    @Test
    void rejectsMissingUidInvalidWorkspaceOrUnknownScopeLetter() {
        assertThatThrownBy(() -> AccessClaimsCodec.decode(Map.of("ws", "BUSINESS")))
            .isInstanceOf(UnauthenticatedException.class);
        assertThatThrownBy(() -> AccessClaimsCodec.decode(Map.of("uid", 7, "ws", "OTHER")))
            .isInstanceOf(UnauthenticatedException.class);
        assertThatThrownBy(() -> AccessClaimsCodec.decode(Map.of(
            "uid", 7, "ws", "BUSINESS", "pm", Map.of("loan.view", "Z"))))
            .isInstanceOf(UnauthenticatedException.class);
    }
}

