package com.shreenidhi.microfin.core.auth;

import static org.assertj.core.api.Assertions.assertThat;

import com.shreenidhi.microfin.common.security.token.ImplicitGrants;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Verifies {@link ImplicitGrants} mirrors {@link AccountPermissions} (T-01 U6, T-25 U9). */
class AccountPermissionsTest {

    @Test
    void implicitGrantsMatchAccountPermissions() {
        Set<String> expectedFull = new HashSet<>(AccountPermissions.IMPLICIT);
        expectedFull.addAll(AccountPermissions.IMPLICIT_FULL);
        assertThat(ImplicitGrants.ALL_CODES).isEqualTo(expectedFull);
    }
}
