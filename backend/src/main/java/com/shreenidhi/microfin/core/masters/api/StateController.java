package com.shreenidhi.microfin.core.masters.api;

import com.shreenidhi.microfin.core.masters.LocationPermissions;
import com.shreenidhi.microfin.core.masters.StateService;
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

/** Administrator endpoints for managing states (T-23 §7). */
@RestController
@RequestMapping("/api/states")
@RequiredArgsConstructor
public class StateController {

    private final StateService stateService;
    private final Validator validator;

    @GetMapping
    @PreAuthorize("hasAuthority('" + LocationPermissions.LOCATION_VIEW + "')")
    public Page<StateView> list(
        @RequestParam(required = false) String q,
        @RequestParam(required = false) Boolean active,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "20") int size
    ) {
        return stateService.page(new StateListQuery(q, active, page, size));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('" + LocationPermissions.LOCATION_VIEW + "')")
    public StateView get(@PathVariable Long id) {
        return stateService.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + LocationPermissions.LOCATION_EDIT + "')")
    public StateView create(@RequestBody StateRequest req) {
        RequestValidation.validate(validator, req);
        return stateService.create(req);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('" + LocationPermissions.LOCATION_EDIT + "')")
    public StateView update(@PathVariable Long id, @RequestBody StateUpdateRequest req) {
        RequestValidation.validate(validator, req);
        return stateService.update(id, req);
    }

    @PostMapping("/{id}/deactivate")
    @PreAuthorize("hasAuthority('" + LocationPermissions.LOCATION_EDIT + "')")
    public StateView deactivate(@PathVariable Long id) {
        return stateService.deactivate(id);
    }

    @PostMapping("/{id}/activate")
    @PreAuthorize("hasAuthority('" + LocationPermissions.LOCATION_EDIT + "')")
    public StateView activate(@PathVariable Long id) {
        return stateService.activate(id);
    }
}
