package com.shreenidhi.microfin.core.menu;

import static org.assertj.core.api.Assertions.assertThat;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.core.menu.MenuTreeBuilder.MenuRow;
import com.shreenidhi.microfin.core.menu.api.MenuNode;
import com.shreenidhi.microfin.core.menu.domain.MenuItemKind;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Unit tests for menu tree filtering, empty-group pruning, and tie-break sorting (T-06 U1). */
class MenuTreeBuilderTest {

    private static final List<MenuRow> SAMPLE_ROWS = List.of(
        new MenuRow(1L, "home", MenuItemKind.ITEM, null, "menu.home", "Home", "/app/home", "home",
            "home.view", RoleLoanType.BOTH, 10, true),
        new MenuRow(2L, "admin", MenuItemKind.GROUP, null, "menu.admin", "Administration", null, "admin",
            null, RoleLoanType.BOTH, 800, false),
        new MenuRow(3L, "roles", MenuItemKind.ITEM, 2L, "menu.roles", "Roles", "/app/roles", "shield",
            "role.view", RoleLoanType.BOTH, 820, false),
        new MenuRow(4L, "users", MenuItemKind.ITEM, 2L, "menu.users", "Users", "/app/users", "people",
            "user.view", RoleLoanType.BOTH, 810, false),
        new MenuRow(5L, "biz-only", MenuItemKind.ITEM, null, "menu.biz-only", "Biz Only", "/app/biz", "store",
            "biz.view", RoleLoanType.BUSINESS, 20, true),
        new MenuRow(6L, "grp-only", MenuItemKind.ITEM, null, "menu.grp-only", "Grp Only", "/app/grp", "people",
            "grp.view", RoleLoanType.GROUP, 20, true)
    );

    @Test
    void filtersByPermissionAndWorkspaceDropsEmptyGroupsAndSortsByOrderThenKey() {
        List<MenuNode> tree = MenuTreeBuilder.buildTree(
            SAMPLE_ROWS,
            LoanType.BUSINESS,
            Set.of("home.view", "user.view", "grp.view")
        );

        assertThat(tree).extracting(MenuNode::key).containsExactly("home", "admin");
        MenuNode admin = tree.get(1);
        assertThat(admin.kind()).isEqualTo(MenuItemKind.GROUP);
        assertThat(admin.path()).isNull();
        assertThat(admin.children()).extracting(MenuNode::key).containsExactly("users");

        List<MenuNode> noAdmin = MenuTreeBuilder.buildTree(
            SAMPLE_ROWS,
            LoanType.BUSINESS,
            Set.of("home.view", "biz.view")
        );
        assertThat(noAdmin).extracting(MenuNode::key).containsExactly("home", "biz-only");

        List<MenuRow> equalSortOrder = List.of(
            new MenuRow(10L, "z-item", MenuItemKind.ITEM, null, "menu.z-item", "Z", "/app/z", "circle",
                "z.view", RoleLoanType.BOTH, 50, true),
            new MenuRow(11L, "a-item", MenuItemKind.ITEM, null, "menu.a-item", "A", "/app/a", "circle",
                "a.view", RoleLoanType.BOTH, 50, true)
        );
        List<MenuNode> sorted = MenuTreeBuilder.buildTree(
            equalSortOrder,
            LoanType.GROUP,
            Set.of("z.view", "a.view")
        );
        assertThat(sorted).extracting(MenuNode::key).containsExactly("a-item", "z-item");
    }
}
