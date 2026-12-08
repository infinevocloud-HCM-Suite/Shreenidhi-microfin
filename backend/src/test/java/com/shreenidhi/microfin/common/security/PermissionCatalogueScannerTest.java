package com.shreenidhi.microfin.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.shreenidhi.microfin.common.security.PermissionCatalogueScanner.PermissionSpec;
import java.util.List;
import org.junit.jupiter.api.Test;

class PermissionCatalogueScannerTest {

    @Test
    void rejectsBadCodeUnknownParentCycleAndDuplicateCode() {
        assertThatThrownBy(() -> PermissionCatalogueScanner.scanClasses(BadCodeHolder.class))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("Home.View");

        assertThatThrownBy(() -> PermissionCatalogueScanner.scanClasses(UnknownParentHolder.class))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("missing.parent");

        assertThatThrownBy(() -> PermissionCatalogueScanner.scanClasses(CycleHolder.class))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("Cycle");

        assertThatThrownBy(() -> PermissionCatalogueScanner.scanClasses(DupOneHolder.class, DupTwoHolder.class))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("dup.code");
    }

    @Test
    void returnsValidSpecsSortedBySortOrderThenCode() {
        List<PermissionSpec> specs = PermissionCatalogueScanner.scanClasses(ValidHolder.class);

        assertThat(specs).extracting(PermissionSpec::code)
            .containsExactly("menu.root", "screen.alpha", "screen.beta");
    }

    static final class BadCodeHolder {
        @PermissionDef(kind = PermissionKind.SCREEN, label = "Bad", loanType = RoleLoanType.BOTH, sortOrder = 1)
        public static final String BAD = "Home.View";
    }

    static final class UnknownParentHolder {
        @PermissionDef(
            kind = PermissionKind.API, label = "Orphan", loanType = RoleLoanType.BOTH,
            parent = "missing.parent", sortOrder = 1)
        public static final String ORPHAN = "orphan.read";
    }

    static final class CycleHolder {
        @PermissionDef(
            kind = PermissionKind.MENU, label = "A", loanType = RoleLoanType.BOTH,
            parent = "cycle.b", sortOrder = 1)
        public static final String A = "cycle.a";

        @PermissionDef(
            kind = PermissionKind.MENU, label = "B", loanType = RoleLoanType.BOTH,
            parent = "cycle.a", sortOrder = 2)
        public static final String B = "cycle.b";
    }

    static final class DupOneHolder {
        @PermissionDef(kind = PermissionKind.API, label = "One", loanType = RoleLoanType.BOTH, sortOrder = 1)
        public static final String ONE = "dup.code";
    }

    static final class DupTwoHolder {
        @PermissionDef(kind = PermissionKind.API, label = "Two", loanType = RoleLoanType.BOTH, sortOrder = 2)
        public static final String TWO = "dup.code";
    }

    static final class ValidHolder {
        @PermissionDef(
            kind = PermissionKind.SCREEN, label = "Beta", loanType = RoleLoanType.BOTH,
            parent = "menu.root", sortOrder = 20)
        public static final String BETA = "screen.beta";

        @PermissionDef(
            kind = PermissionKind.SCREEN, label = "Alpha", loanType = RoleLoanType.BOTH,
            parent = "menu.root", sortOrder = 20)
        public static final String ALPHA = "screen.alpha";

        @PermissionDef(kind = PermissionKind.MENU, label = "Root", loanType = RoleLoanType.BOTH, sortOrder = 10)
        public static final String ROOT = "menu.root";
    }
}

