package com.shreenidhi.microfin.core.identity.api;

import com.shreenidhi.microfin.core.identity.CorePermissions;
import com.shreenidhi.microfin.core.identity.RoleService;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Administrator endpoints for managing RBAC roles and their permission grants (T-24 §7). */
@RestController
@RequestMapping("/api/roles")
@RequiredArgsConstructor
public class RoleController {

    private final RoleService roleService;
    private final Validator validator;

    @GetMapping
    @PreAuthorize("hasAuthority('" + CorePermissions.ROLE_VIEW + "')")
    public List<RoleSummary> list() {
        return roleService.list();
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('" + CorePermissions.ROLE_VIEW + "')")
    public RoleDetail get(@PathVariable Long id) {
        return roleService.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + CorePermissions.ROLE_EDIT + "')")
    public RoleDetail create(@RequestBody RoleCreateRequest req) {
        validate(req);
        return roleService.create(req);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('" + CorePermissions.ROLE_EDIT + "')")
    public RoleDetail update(@PathVariable Long id, @RequestBody RoleUpdateRequest req) {
        validate(req);
        return roleService.update(id, req);
    }

    @PostMapping("/{id}/deactivate")
    @PreAuthorize("hasAuthority('" + CorePermissions.ROLE_EDIT + "')")
    public RoleDetail deactivate(@PathVariable Long id) {
        return roleService.deactivate(id);
    }

    @PostMapping("/{id}/activate")
    @PreAuthorize("hasAuthority('" + CorePermissions.ROLE_EDIT + "')")
    public RoleDetail activate(@PathVariable Long id) {
        return roleService.activate(id);
    }

    private <T> void validate(T payload) {
        Set<ConstraintViolation<T>> violations = validator.validate(payload);
        if (!violations.isEmpty()) {
            throw new ConstraintViolationException(violations);
        }
    }
}
