package com.shreenidhi.microfin.core.menu;

import static org.assertj.core.api.Assertions.assertThat;

import com.shreenidhi.microfin.core.menu.api.MenuLeaf;
import com.shreenidhi.microfin.core.menu.api.MenuNode;
import com.shreenidhi.microfin.core.menu.domain.MenuItemKind;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Unit tests for landing path resolution from phone bar and drawer fallback (T-06 U3). */
class LandingPathTest {

    @Test
    void choosesFirstBarPathElseFirstDrawerPathElseNull() {
        MenuLeaf barFirst = new MenuLeaf("collect", "menu.collect", "Collect", "/app/collect", "wallet");
        MenuNode drawerFirst = new MenuNode(
            "users", MenuItemKind.ITEM, "menu.users", "Users", "/app/users", "people", List.of()
        );

        assertThat(MenuTreeBuilder.landingPath(List.of(barFirst), List.of(drawerFirst)))
            .isEqualTo("/app/collect");
        assertThat(MenuTreeBuilder.landingPath(List.of(), List.of(drawerFirst)))
            .isEqualTo("/app/users");
        assertThat(MenuTreeBuilder.landingPath(List.of(), List.of()))
            .isNull();
    }
}
