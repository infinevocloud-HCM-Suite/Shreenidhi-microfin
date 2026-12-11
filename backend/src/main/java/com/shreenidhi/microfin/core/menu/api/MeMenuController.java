package com.shreenidhi.microfin.core.menu.api;

import com.shreenidhi.microfin.core.auth.AccountPermissions;
import com.shreenidhi.microfin.core.menu.MenuService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Returns the authenticated caller's permission-filtered navigation tree and phone bottom bar (T-06 §7). */
@RestController
@RequestMapping("/api/me/menu")
@RequiredArgsConstructor
public class MeMenuController {

    private final MenuService menuService;

    @GetMapping
    @PreAuthorize("hasAuthority('" + AccountPermissions.ACCOUNT_MENU_VIEW + "')")
    public ResponseEntity<MenuView> getMenu() {
        return ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .body(menuService.forCurrentUser());
    }
}
