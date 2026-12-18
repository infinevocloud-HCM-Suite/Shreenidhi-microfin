package com.shreenidhi.microfin.core.menu;

import static org.assertj.core.api.Assertions.assertThat;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.core.menu.MenuTreeBuilder.MenuRow;
import com.shreenidhi.microfin.core.menu.MenuTreeBuilder.PinRow;
import com.shreenidhi.microfin.core.menu.api.MenuLeaf;
import com.shreenidhi.microfin.core.menu.api.MenuNode;
import com.shreenidhi.microfin.core.menu.domain.MenuItemKind;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Unit tests for phone bottom-bar pin ordering, filtering, and drawer fill (T-06 U2). */
class PhoneBarComposerTest {

    private static MenuRow item(long id, String key, int sortOrder, boolean phoneAllowed) {
        return new MenuRow(
            id, key, MenuItemKind.ITEM, null, "menu." + key, key, "/app/" + key, "circle",
            key + ".view", RoleLoanType.BOTH, sortOrder, phoneAllowed
        );
    }

    @Test
    void ordersPinsBySlotAndRoleNameSkipsIneligibleAndCapsAtFour() {
        MenuRow x = item(1L, "item-x", 30, true);
        MenuRow y = item(2L, "item-y", 40, true);
        MenuRow a = item(3L, "desk-a", 10, false);
        MenuRow b = item(4L, "fill-b", 20, true);
        MenuRow c = item(5L, "fill-c", 50, true);
        MenuRow d = item(6L, "fill-d", 60, true);
        MenuRow hidden = item(7L, "hidden-h", 5, true);

        List<MenuRow> rows = List.of(x, y, a, b, c, d, hidden);
        List<MenuNode> drawer = MenuTreeBuilder.flatten(MenuTreeBuilder.buildTree(
            rows, LoanType.BUSINESS,
            Set.of("item-x.view", "item-y.view", "desk-a.view", "fill-b.view", "fill-c.view", "fill-d.view")
        ));

        List<PinRow> pins = List.of(
            new PinRow(y.id(), (byte) 1, "Tele", 2L),
            new PinRow(x.id(), (byte) 1, "Agent", 1L),
            new PinRow(x.id(), (byte) 2, "Tele", 2L),
            new PinRow(hidden.id(), (byte) 1, "AA-First", 3L),
            new PinRow(a.id(), (byte) 1, "AB-Second", 4L)
        );

        List<MenuLeaf> bar = MenuTreeBuilder.composePhoneBar(rows, drawer, pins);
        assertThat(bar).extracting(MenuLeaf::key)
            .containsExactly("item-x", "item-y", "fill-b", "fill-c");
    }

    @Test
    void fillsFromDrawerSkippingDesktopOnlyItems() {
        MenuRow a = item(1L, "desk-a", 10, false);
        MenuRow b = item(2L, "mob-b", 20, true);
        MenuRow c = item(3L, "mob-c", 30, true);
        List<MenuRow> rows = List.of(a, b, c);
        List<MenuNode> drawer = MenuTreeBuilder.flatten(MenuTreeBuilder.buildTree(
            rows, LoanType.BUSINESS, Set.of("desk-a.view", "mob-b.view", "mob-c.view")
        ));

        List<MenuLeaf> bar = MenuTreeBuilder.composePhoneBar(rows, drawer, List.of());
        assertThat(bar).extracting(MenuLeaf::key).containsExactly("mob-b", "mob-c");
    }
}
