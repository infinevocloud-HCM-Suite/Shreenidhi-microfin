package com.shreenidhi.microfin.core.auth;

import static org.assertj.core.api.Assertions.assertThat;

import com.shreenidhi.microfin.common.security.token.ImplicitGrants;
import org.junit.jupiter.api.Test;

/** Verifies {@link ImplicitGrants} mirrors {@link AccountPermissions#IMPLICIT} (T-01 U6). */
class AccountPermissionsTest {

    @Test
    void implicitGrantsMatchAccountPermissions() {
        assertThat(ImplicitGrants.ALL_CODES).isEqualTo(AccountPermissions.IMPLICIT);
    }
}
