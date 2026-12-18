package com.shreenidhi.microfin.core.menu.api;

import com.shreenidhi.microfin.core.menu.domain.MenuItemKind;
import java.util.List;

/** Node in the navigation tree: either a {@code GROUP} with children or a leaf {@code ITEM}. */
public record MenuNode(
    String key,
    MenuItemKind kind,
    String labelKey,
    String label,
    String path,
    String icon,
    List<MenuNode> children
) {
}
