package com.shreenidhi.microfin.core.masters.api;

import com.shreenidhi.microfin.core.masters.LocationOptionsService;
import com.shreenidhi.microfin.core.masters.LocationPermissions;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Read-only active location options for dropdown pickers (T-23 §7, rule 22). */
@RestController
@RequestMapping("/api/locations")
@RequiredArgsConstructor
public class LocationOptionsController {

    private final LocationOptionsService locationOptionsService;

    @GetMapping("/options")
    @PreAuthorize("hasAnyAuthority('"
        + LocationPermissions.LOCATION_READ + "', '"
        + LocationPermissions.LOCATION_VIEW + "')")
    public LocationOptions options() {
        return locationOptionsService.options();
    }
}
