package com.shreenidhi.microfin.core.identity.api;

import com.shreenidhi.microfin.core.identity.CorePermissions;
import com.shreenidhi.microfin.core.identity.PermissionCatalogueService;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Read-only API exposing the seeded permission catalogue tree for Roles (T-24) and Menu (T-06). */
@RestController
@RequestMapping("/api/permissions")
@RequiredArgsConstructor
public class PermissionController {

    private final PermissionCatalogueService catalogueService;

    @GetMapping
    @PreAuthorize("hasAuthority('" + CorePermissions.PERMISSION_VIEW + "')")
    public List<PermissionNode> listCatalogue() {
        return catalogueService.tree();
    }
}

