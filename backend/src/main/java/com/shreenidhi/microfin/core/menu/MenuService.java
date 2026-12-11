package com.shreenidhi.microfin.core.menu;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.CurrentUsers;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.core.menu.MenuTreeBuilder.MenuRow;
import com.shreenidhi.microfin.core.menu.MenuTreeBuilder.PinRow;
import com.shreenidhi.microfin.core.menu.api.MenuLeaf;
import com.shreenidhi.microfin.core.menu.api.MenuNode;
import com.shreenidhi.microfin.core.menu.api.MenuView;
import com.shreenidhi.microfin.core.menu.domain.MenuItemRepository;
import com.shreenidhi.microfin.core.menu.domain.MenuItemRepository.MenuItemRow;
import com.shreenidhi.microfin.core.menu.domain.RolePhoneBarRepository;
import com.shreenidhi.microfin.core.menu.domain.RolePhoneBarRepository.UserPinRow;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Computes the caller's permission-filtered navigation tree, phone bottom bar, and landing route (T-06 §8). */
@Slf4j
@Service
@RequiredArgsConstructor
public class MenuService {

    private final MenuItemRepository menuItemRepository;
    private final RolePhoneBarRepository rolePhoneBarRepository;

    @Transactional(readOnly = true)
    public MenuView forCurrentUser() {
        CurrentUser user = CurrentUsers.require();
        LoanType workspace = user.loanType();
        if (workspace == null) {
            return new MenuView(null, List.of(), List.of(), null);
        }

        List<MenuRow> rows = menuItemRepository.findAllWithPermissionCode().stream()
            .map(MenuService::toMenuRow)
            .toList();
        List<MenuNode> tree = MenuTreeBuilder.buildTree(rows, workspace, user.actions());
        List<MenuNode> drawer = MenuTreeBuilder.flatten(tree);

        Set<RoleLoanType> matchingLoanTypes = Set.of(RoleLoanType.valueOf(workspace.name()), RoleLoanType.BOTH);
        List<PinRow> pins = rolePhoneBarRepository.findForUser(user.userId(), matchingLoanTypes).stream()
            .map(MenuService::toPinRow)
            .toList();

        List<MenuLeaf> bar = MenuTreeBuilder.composePhoneBar(rows, drawer, pins);
        String landingPath = MenuTreeBuilder.landingPath(bar, drawer);

        log.debug("Menu resolved for workspace {}: {} top-level nodes, {} phone shortcuts",
            workspace, tree.size(), bar.size());
        return new MenuView(workspace, tree, bar, landingPath);
    }

    static MenuRow toMenuRow(MenuItemRow r) {
        return new MenuRow(
            r.getId(),
            r.getKey(),
            r.getKind(),
            r.getParentId(),
            r.getLabelKey(),
            r.getLabel(),
            r.getPath(),
            r.getIcon(),
            r.getPermissionCode(),
            r.getLoanType(),
            r.getSortOrder(),
            r.isPhoneBarAllowed()
        );
    }

    private static PinRow toPinRow(UserPinRow r) {
        return new PinRow(r.getMenuItemId(), r.getSlot(), r.getRoleName(), r.getRoleId());
    }
}
