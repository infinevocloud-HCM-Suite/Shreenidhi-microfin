package com.shreenidhi.microfin.core.masters.api;

import com.shreenidhi.microfin.core.auth.AccountPermissions;
import com.shreenidhi.microfin.core.masters.MyBranchesService;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Returns branches the caller can filter on for a permission (T-25 rule 13). */
@RestController
@RequestMapping("/api/me")
@RequiredArgsConstructor
public class MyBranchesController {

    private final MyBranchesService myBranchesService;

    @PreAuthorize("hasAuthority('" + AccountPermissions.ACCOUNT_BRANCHES + "')")
    @GetMapping("/branches")
    public ResponseEntity<List<LocationOptions.BranchOption>> branches(
        @RequestParam(name = "permission", required = false) String permission
    ) {
        return ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .body(myBranchesService.forPermission(permission));
    }
}
