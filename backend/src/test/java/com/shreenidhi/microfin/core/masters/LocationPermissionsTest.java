package com.shreenidhi.microfin.core.masters;

import static org.assertj.core.api.Assertions.assertThat;

import com.shreenidhi.microfin.common.security.PermissionCatalogueScanner;
import com.shreenidhi.microfin.common.security.PermissionCatalogueScanner.PermissionSpec;
import com.shreenidhi.microfin.common.security.PermissionKind;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/** Unit tests verifying {@link LocationPermissions} metadata (T-23 U5). */
class LocationPermissionsTest {

    @Test // U5
    void locationPermissionConstantsHaveExpectedMetadata() {
        Map<String, PermissionSpec> byCode = PermissionCatalogueScanner
            .scanMainPackage("com.shreenidhi.microfin.core.masters")
            .stream()
            .collect(Collectors.toMap(PermissionSpec::code, Function.identity()));

        assertThat(byCode.keySet()).containsExactlyInAnyOrder(
            LocationPermissions.LOCATION_VIEW,
            LocationPermissions.LOCATION_EDIT,
            LocationPermissions.LOCATION_READ);

        PermissionSpec view = byCode.get(LocationPermissions.LOCATION_VIEW);
        assertThat(view.kind()).isEqualTo(PermissionKind.SCREEN);
        assertThat(view.parent()).isEmpty();
        assertThat(view.loanType()).isEqualTo(RoleLoanType.BOTH);
        assertThat(view.sortOrder()).isEqualTo(840);
        assertThat(view.scopeApplies()).isFalse();

        PermissionSpec edit = byCode.get(LocationPermissions.LOCATION_EDIT);
        assertThat(edit.kind()).isEqualTo(PermissionKind.BUTTON);
        assertThat(edit.parent()).isEqualTo(LocationPermissions.LOCATION_VIEW);
        assertThat(edit.loanType()).isEqualTo(RoleLoanType.BOTH);
        assertThat(edit.sortOrder()).isEqualTo(841);
        assertThat(edit.scopeApplies()).isFalse();

        PermissionSpec read = byCode.get(LocationPermissions.LOCATION_READ);
        assertThat(read.kind()).isEqualTo(PermissionKind.API);
        assertThat(read.parent()).isEmpty();
        assertThat(read.loanType()).isEqualTo(RoleLoanType.BOTH);
        assertThat(read.sortOrder()).isEqualTo(845);
        assertThat(read.scopeApplies()).isFalse();
    }
}
