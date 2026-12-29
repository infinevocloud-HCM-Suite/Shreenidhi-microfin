package com.shreenidhi.microfin.common.security.token;

import static org.assertj.core.api.Assertions.assertThat;

import com.shreenidhi.microfin.common.security.DataScope;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link ImplicitGrants} (T-01 U4, T-25 U8). */
class ImplicitGrantsTest {

    @Test
    void grantsStageAppropriateAccountCodesWithAllScope() {
        assertThat(ImplicitGrants.forStage(TokenStage.PWD))
            .containsOnlyKeys("account.view", "account.password.change", "account.logout")
            .values().containsOnly(DataScope.ALL);

        assertThat(ImplicitGrants.forStage(TokenStage.WS))
            .containsOnlyKeys("account.view", "account.password.change", "account.workspace.pick", "account.logout")
            .values().containsOnly(DataScope.ALL);

        assertThat(ImplicitGrants.forStage(TokenStage.FULL))
            .containsOnlyKeys(
                "account.view",
                "account.password.change",
                "account.workspace.pick",
                "account.logout",
                "account.menu.view",
                "account.branches",
                "account.file.view",
                "account.language.change"
            )
            .values().containsOnly(DataScope.ALL);
    }
}
