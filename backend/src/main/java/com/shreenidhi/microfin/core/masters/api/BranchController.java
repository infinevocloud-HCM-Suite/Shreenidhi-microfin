package com.shreenidhi.microfin.core.masters.api;

import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.core.masters.BranchService;
import com.shreenidhi.microfin.core.masters.LocationPermissions;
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

/** Administrator endpoints for managing branches (T-23 §7). */
@RestController
@RequestMapping("/api/branches")
@RequiredArgsConstructor
public class BranchController {

    private final BranchService branchService;
    private final Validator validator;

    @GetMapping
    @PreAuthorize("hasAuthority('" + LocationPermissions.LOCATION_VIEW + "')")
    public Page<BranchView> list(
        @RequestParam(required = false) String q,
        @RequestParam(required = false) Long stateId,
        @RequestParam(required = false) Long regionId,
        @RequestParam(required = false) RoleLoanType branchType,
        @RequestParam(required = false) Boolean active,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "20") int size
    ) {
        return branchService.page(new BranchListQuery(q, stateId, regionId, branchType, active, page, size));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('" + LocationPermissions.LOCATION_VIEW + "')")
    public BranchView get(@PathVariable Long id) {
        return branchService.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + LocationPermissions.LOCATION_EDIT + "')")
    public BranchView create(@RequestBody BranchRequest req) {
        RequestValidation.validate(validator, req);
        return branchService.create(req);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('" + LocationPermissions.LOCATION_EDIT + "')")
    public BranchView update(@PathVariable Long id, @RequestBody BranchUpdateRequest req) {
        RequestValidation.validate(validator, req);
        return branchService.update(id, req);
    }

    @PostMapping("/{id}/deactivate")
    @PreAuthorize("hasAuthority('" + LocationPermissions.LOCATION_EDIT + "')")
    public BranchView deactivate(@PathVariable Long id) {
        return branchService.deactivate(id);
    }

    @PostMapping("/{id}/activate")
    @PreAuthorize("hasAuthority('" + LocationPermissions.LOCATION_EDIT + "')")
    public BranchView activate(@PathVariable Long id) {
        return branchService.activate(id);
    }
}
