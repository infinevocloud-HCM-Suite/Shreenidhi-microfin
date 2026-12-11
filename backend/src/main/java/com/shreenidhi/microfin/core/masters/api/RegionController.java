package com.shreenidhi.microfin.core.masters.api;

import com.shreenidhi.microfin.core.masters.LocationPermissions;
import com.shreenidhi.microfin.core.masters.RegionService;
import jakarta.validation.Validator;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Administrator endpoints for managing regions (T-23 §7). */
@RestController
@RequestMapping("/api/regions")
@RequiredArgsConstructor
public class RegionController {

    private final RegionService regionService;
    private final Validator validator;

    @GetMapping
    @PreAuthorize("hasAuthority('" + LocationPermissions.LOCATION_VIEW + "')")
    public Page<RegionView> list(
        @RequestParam(required = false) String q,
        @RequestParam(required = false) Long stateId,
        @RequestParam(required = false) Boolean active,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "20") int size
    ) {
        return regionService.page(new RegionListQuery(q, stateId, active, page, size));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('" + LocationPermissions.LOCATION_VIEW + "')")
    public RegionView get(@PathVariable Long id) {
        return regionService.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + LocationPermissions.LOCATION_EDIT + "')")
    public RegionView create(@RequestBody RegionRequest req) {
        RequestValidation.validate(validator, req);
        return regionService.create(req);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('" + LocationPermissions.LOCATION_EDIT + "')")
    public RegionView update(@PathVariable Long id, @RequestBody RegionUpdateRequest req) {
        RequestValidation.validate(validator, req);
        return regionService.update(id, req);
    }

    @PostMapping("/{id}/deactivate")
    @PreAuthorize("hasAuthority('" + LocationPermissions.LOCATION_EDIT + "')")
    public RegionView deactivate(@PathVariable Long id) {
        return regionService.deactivate(id);
    }

    @PostMapping("/{id}/activate")
    @PreAuthorize("hasAuthority('" + LocationPermissions.LOCATION_EDIT + "')")
    public RegionView activate(@PathVariable Long id) {
        return regionService.activate(id);
    }
}
