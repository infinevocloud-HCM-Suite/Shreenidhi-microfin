package com.shreenidhi.microfin.core.menu.api;

import com.shreenidhi.microfin.common.LoanType;
import java.util.List;

/** Caller-specific navigation tree, phone bottom-bar shortcuts, and landing route (T-06 §6). */
public record MenuView(
    LoanType workspace,
    List<MenuNode> items,
    List<MenuLeaf> phoneBar,
    String landingPath
) {
}
