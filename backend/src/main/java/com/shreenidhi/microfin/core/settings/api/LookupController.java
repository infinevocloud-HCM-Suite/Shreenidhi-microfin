package com.shreenidhi.microfin.core.settings.api;

import com.shreenidhi.microfin.core.settings.LookupService;
import com.shreenidhi.microfin.core.settings.SettingsPermissions;
import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Read-only lookup list endpoint used by application and master forms. */
@RestController
@RequestMapping("/api/lookups")
public class LookupController {

    private final LookupService lookupService;

    public LookupController(LookupService lookupService) {
        this.lookupService = lookupService;
    }

    @GetMapping("/{typeCode}")
    @PreAuthorize("hasAuthority('" + SettingsPermissions.LOOKUP_READ + "')")
    public List<LookupValueDto> values(
        @PathVariable String typeCode,
        @RequestParam(defaultValue = "false") boolean includeInactive
    ) {
        return lookupService.values(typeCode, includeInactive);
    }
}
