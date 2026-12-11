package com.shreenidhi.microfin.core.menu;

import com.shreenidhi.microfin.common.error.FieldValidationError;
import com.shreenidhi.microfin.common.error.FieldValidationException;
import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.core.audit.AuditEvent;
import com.shreenidhi.microfin.core.audit.AuditLogService;
import com.shreenidhi.microfin.core.audit.domain.AuditAction;
import com.shreenidhi.microfin.core.identity.RoleRules;
import com.shreenidhi.microfin.core.identity.domain.Role;
import com.shreenidhi.microfin.core.identity.domain.RolePermissionRepository;
import com.shreenidhi.microfin.core.identity.domain.RolePermissionRepository.GrantRow;
import com.shreenidhi.microfin.core.identity.domain.RoleRepository;
import com.shreenidhi.microfin.core.menu.MenuTreeBuilder.MenuRow;
import com.shreenidhi.microfin.core.menu.PhoneBarRules.MenuItemMeta;
import com.shreenidhi.microfin.core.menu.api.PhoneBarOption;
import com.shreenidhi.microfin.core.menu.api.RolePhoneBarView;
import com.shreenidhi.microfin.core.menu.domain.MenuItem;
import com.shreenidhi.microfin.core.menu.domain.MenuItemKind;
import com.shreenidhi.microfin.core.menu.domain.MenuItemRepository;
import com.shreenidhi.microfin.core.menu.domain.RolePhoneBar;
import com.shreenidhi.microfin.core.menu.domain.RolePhoneBarRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Manages per-role phone bottom-bar shortcuts (T-06 rules 16–19, §8). */
@Service
@RequiredArgsConstructor
public class RolePhoneBarService {

    private final RoleRepository roleRepository;
    private final RolePermissionRepository rolePermissionRepository;
    private final MenuItemRepository menuItemRepository;
    private final RolePhoneBarRepository rolePhoneBarRepository;
    private final AuditLogService auditLogService;

    @Transactional(readOnly = true)
    public RolePhoneBarView get(Long roleId) {
        Role role = roleRepository.findById(roleId)
            .orElseThrow(() -> new NotFoundException("Role", roleId));
        List<String> itemKeys = rolePhoneBarRepository.findItemKeysByRoleIdOrderBySlot(roleId);
        return new RolePhoneBarView(roleId, itemKeys, buildOptions(role.getLoanType()));
    }

    @Transactional
    public RolePhoneBarView replace(Long roleId, List<String> itemKeys) {
        Role role = roleRepository.findForUpdateById(roleId)
            .orElseThrow(() -> new NotFoundException("Role", roleId));

        List<String> keys = itemKeys == null ? List.of() : List.copyOf(itemKeys);
        Map<String, MenuItem> loadedItems = keys.isEmpty()
            ? Map.of()
            : menuItemRepository.findByItemKeyIn(keys).stream()
                .collect(Collectors.toMap(MenuItem::getItemKey, Function.identity()));
        Map<String, MenuItemMeta> metaByKey = loadedItems.entrySet().stream()
            .collect(Collectors.toMap(
                Map.Entry::getKey,
                e -> toMeta(e.getValue())
            ));

        Set<String> grantedCodes = rolePermissionRepository.findRoleGrantRows(roleId).stream()
            .map(GrantRow::getCode)
            .collect(Collectors.toSet());

        List<FieldValidationError> errors = PhoneBarRules.validate(role.getLoanType(), grantedCodes, keys, metaByKey);
        if (!errors.isEmpty()) {
            throw new FieldValidationException(errors);
        }

        List<String> before = rolePhoneBarRepository.findItemKeysByRoleIdOrderBySlot(roleId);
        if (before.equals(keys)) {
            return new RolePhoneBarView(roleId, before, buildOptions(role.getLoanType()));
        }

        rolePhoneBarRepository.deleteByRoleId(roleId);
        rolePhoneBarRepository.flush();

        if (!keys.isEmpty()) {
            List<RolePhoneBar> rows = new ArrayList<>(keys.size());
            for (int i = 0; i < keys.size(); i++) {
                RolePhoneBar row = new RolePhoneBar();
                row.setRoleId(roleId);
                row.setMenuItemId(loadedItems.get(keys.get(i)).getId());
                row.setSlot((byte) (i + 1));
                rows.add(row);
            }
            rolePhoneBarRepository.saveAll(rows);
        }

        auditLogService.record(new AuditEvent(
            "sn_core",
            "role_phone_bar",
            roleId,
            AuditAction.UPDATE,
            Map.of("itemKeys", before),
            Map.of("itemKeys", keys),
            null
        ));

        return new RolePhoneBarView(roleId, keys, buildOptions(role.getLoanType()));
    }

    private List<PhoneBarOption> buildOptions(RoleLoanType roleLoanType) {
        List<MenuRow> allRows = menuItemRepository.findAllWithPermissionCode().stream()
            .map(MenuService::toMenuRow)
            .toList();
        return MenuTreeBuilder.fullDrawerOrder(allRows).stream()
            .filter(r -> r.kind() == MenuItemKind.ITEM
                && r.phoneBarAllowed()
                && RoleRules.fits(roleLoanType, r.loanType()))
            .map(r -> new PhoneBarOption(
                r.key(),
                r.labelKey(),
                r.label(),
                r.icon(),
                r.permissionCode(),
                r.loanType()
            ))
            .toList();
    }

    private static MenuItemMeta toMeta(MenuItem item) {
        String permCode = item.getPermission() == null ? null : item.getPermission().getCode();
        return new MenuItemMeta(
            item.getItemKey(),
            item.getKind(),
            item.isPhoneBarAllowed(),
            item.getLoanType(),
            permCode
        );
    }
}
