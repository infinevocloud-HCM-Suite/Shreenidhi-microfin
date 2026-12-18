package com.shreenidhi.microfin.core.menu;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.core.menu.api.MenuLeaf;
import com.shreenidhi.microfin.core.menu.api.MenuNode;
import com.shreenidhi.microfin.core.menu.domain.MenuItemKind;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Pure helpers for building the filtered menu tree, phone bottom bar, and landing path (T-06 rules 9–15). */
final class MenuTreeBuilder {

    static final int MAX_PHONE_BAR_ITEMS = 4;

    private static final Comparator<MenuRow> ROW_ORDER =
        Comparator.comparingInt(MenuRow::sortOrder).thenComparing(MenuRow::key);

    private static final Comparator<PinRow> PIN_ORDER =
        Comparator.comparingInt(PinRow::slot).thenComparing(PinRow::roleName).thenComparingLong(PinRow::roleId);

    private MenuTreeBuilder() {
    }

    static List<MenuNode> buildTree(List<MenuRow> rows, LoanType workspace, Set<String> heldActions) {
        if (workspace == null || rows == null || rows.isEmpty()) {
            return List.of();
        }
        Set<String> actions = heldActions == null ? Set.of() : heldActions;
        List<MenuRow> sorted = rows.stream().sorted(ROW_ORDER).toList();

        Map<Long, List<MenuNode>> childrenByParent = new LinkedHashMap<>();
        for (MenuRow row : sorted) {
            if (row.parentId() != null
                && row.kind() == MenuItemKind.ITEM
                && fitsWorkspace(row.loanType(), workspace)
                && row.permissionCode() != null
                && actions.contains(row.permissionCode())) {
                childrenByParent
                    .computeIfAbsent(row.parentId(), ignored -> new ArrayList<>())
                    .add(toLeafNode(row));
            }
        }

        List<MenuNode> roots = new ArrayList<>();
        for (MenuRow row : sorted) {
            if (row.parentId() != null || !fitsWorkspace(row.loanType(), workspace)) {
                continue;
            }
            if (row.kind() == MenuItemKind.GROUP) {
                List<MenuNode> children = childrenByParent.get(row.id());
                if (children != null && !children.isEmpty()) {
                    roots.add(new MenuNode(
                        row.key(),
                        MenuItemKind.GROUP,
                        row.labelKey(),
                        row.label(),
                        null,
                        row.icon(),
                        List.copyOf(children)
                    ));
                }
            } else if (row.kind() == MenuItemKind.ITEM
                && row.permissionCode() != null
                && actions.contains(row.permissionCode())) {
                roots.add(toLeafNode(row));
            }
        }
        return List.copyOf(roots);
    }

    static List<MenuNode> flatten(List<MenuNode> tree) {
        if (tree == null || tree.isEmpty()) {
            return List.of();
        }
        List<MenuNode> flat = new ArrayList<>();
        for (MenuNode node : tree) {
            if (node.kind() == MenuItemKind.ITEM) {
                flat.add(node);
            } else if (node.children() != null) {
                flat.addAll(flatten(node.children()));
            }
        }
        return List.copyOf(flat);
    }

    static List<MenuLeaf> composePhoneBar(List<MenuRow> rows, List<MenuNode> drawer, List<PinRow> pins) {
        if (drawer == null || drawer.isEmpty()) {
            return List.of();
        }
        Map<Long, MenuRow> rowsById = rows.stream()
            .collect(Collectors.toMap(MenuRow::id, Function.identity(), (a, b) -> a));
        Map<String, MenuRow> rowsByKey = rows.stream()
            .collect(Collectors.toMap(MenuRow::key, Function.identity(), (a, b) -> a));
        Set<String> keptKeys = drawer.stream().map(MenuNode::key).collect(Collectors.toSet());

        List<MenuLeaf> bar = new ArrayList<>(MAX_PHONE_BAR_ITEMS);
        Set<String> addedKeys = new LinkedHashSet<>();

        if (pins != null && !pins.isEmpty()) {
            List<PinRow> orderedPins = pins.stream().sorted(PIN_ORDER).toList();
            for (PinRow pin : orderedPins) {
                MenuRow row = rowsById.get(pin.menuItemId());
                if (row != null
                    && row.kind() == MenuItemKind.ITEM
                    && row.phoneBarAllowed()
                    && keptKeys.contains(row.key())
                    && addedKeys.add(row.key())) {
                    bar.add(new MenuLeaf(row.key(), row.labelKey(), row.label(), row.path(), row.icon()));
                    if (bar.size() == MAX_PHONE_BAR_ITEMS) {
                        return List.copyOf(bar);
                    }
                }
            }
        }

        for (MenuNode node : drawer) {
            MenuRow row = rowsByKey.get(node.key());
            if (row != null && row.phoneBarAllowed() && addedKeys.add(node.key())) {
                bar.add(new MenuLeaf(node.key(), node.labelKey(), node.label(), node.path(), node.icon()));
                if (bar.size() == MAX_PHONE_BAR_ITEMS) {
                    break;
                }
            }
        }
        return List.copyOf(bar);
    }

    static String landingPath(List<MenuLeaf> phoneBar, List<MenuNode> drawer) {
        if (phoneBar != null && !phoneBar.isEmpty()) {
            return phoneBar.getFirst().path();
        }
        if (drawer != null && !drawer.isEmpty()) {
            return drawer.getFirst().path();
        }
        return null;
    }

    static List<MenuRow> fullDrawerOrder(List<MenuRow> rows) {
        if (rows == null || rows.isEmpty()) {
            return List.of();
        }
        List<MenuRow> sorted = rows.stream().sorted(ROW_ORDER).toList();
        Map<Long, List<MenuRow>> childrenByParent = new LinkedHashMap<>();
        for (MenuRow row : sorted) {
            if (row.parentId() != null && row.kind() == MenuItemKind.ITEM) {
                childrenByParent.computeIfAbsent(row.parentId(), ignored -> new ArrayList<>()).add(row);
            }
        }
        List<MenuRow> ordered = new ArrayList<>();
        for (MenuRow row : sorted) {
            if (row.parentId() != null) {
                continue;
            }
            if (row.kind() == MenuItemKind.GROUP) {
                List<MenuRow> children = childrenByParent.get(row.id());
                if (children != null) {
                    ordered.addAll(children);
                }
            } else {
                ordered.add(row);
            }
        }
        return List.copyOf(ordered);
    }

    static boolean fitsWorkspace(RoleLoanType itemLoanType, LoanType workspace) {
        if (itemLoanType == null || workspace == null) {
            return false;
        }
        return itemLoanType == RoleLoanType.BOTH || itemLoanType.name().equals(workspace.name());
    }

    private static MenuNode toLeafNode(MenuRow row) {
        return new MenuNode(
            row.key(),
            MenuItemKind.ITEM,
            row.labelKey(),
            row.label(),
            row.path(),
            row.icon(),
            List.of()
        );
    }

    record MenuRow(
        Long id,
        String key,
        MenuItemKind kind,
        Long parentId,
        String labelKey,
        String label,
        String path,
        String icon,
        String permissionCode,
        RoleLoanType loanType,
        int sortOrder,
        boolean phoneBarAllowed
    ) {
    }

    record PinRow(Long menuItemId, byte slot, String roleName, Long roleId) {
    }
}
