package com.shreenidhi.microfin.common.security;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.annotation.Import;

/** Proves invalid {@code @PermissionDef} entries fail Spring context startup naming the bad code (I11). */
class InvalidPermissionStartupTest {

    @SpringBootConfiguration
    @Import(PermissionCatalogueScanner.class)
    static class ScannerOnlyApp {
    }

    @AfterEach
    void clearRegistry() {
        DataScopes.clearRegistry();
    }

    @Test
    void startupFailsWhenTestPermissionsClassHasInvalidCode() {
        assertThatThrownBy(() -> new SpringApplicationBuilder(ScannerOnlyApp.class)
            .web(WebApplicationType.NONE)
            .properties(
                "app.permissions.scan-packages=com.shreenidhi.microfin_bad_perm_fixtures",
                "app.permissions.include-test-classes=true")
            .run())
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("Invalid.Code");
    }
}

