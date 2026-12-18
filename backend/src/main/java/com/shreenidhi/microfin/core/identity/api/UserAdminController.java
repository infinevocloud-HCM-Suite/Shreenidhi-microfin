package com.shreenidhi.microfin.core.identity.api;

import com.shreenidhi.microfin.core.identity.CorePermissions;
import com.shreenidhi.microfin.core.identity.UserAdminService;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Administrator endpoints for managing staff users, role assignments, and branch links (T-24 §7). */
@RestController
@RequestMapping("/api/users")
@RequiredArgsConstructor
public class UserAdminController {

    private final UserAdminService userAdminService;
    private final Validator validator;

    @GetMapping("/form-options")
    @PreAuthorize("hasAuthority('" + CorePermissions.USER_EDIT + "')")
    public UserFormOptions formOptions() {
        return userAdminService.formOptions();
    }

    @GetMapping
    @PreAuthorize("hasAuthority('" + CorePermissions.USER_VIEW + "')")
    public Page<UserSummary> list(
        @RequestParam(required = false) String q,
        @RequestParam(required = false) Long branchId,
        @RequestParam(required = false) Long roleId,
        @RequestParam(required = false) Boolean active,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "20") int size
    ) {
        return userAdminService.page(new UserListQuery(q, branchId, roleId, active, page, size));
    }

    @GetMapping("/{id}/edit")
    @PreAuthorize("hasAuthority('" + CorePermissions.USER_EDIT + "')")
    public UserEditView getForEdit(@PathVariable Long id) {
        return userAdminService.getForEdit(id);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('" + CorePermissions.USER_VIEW + "')")
    public UserDetail get(@PathVariable Long id) {
        return userAdminService.get(id);
    }

    @PostMapping
    @PreAuthorize("hasAuthority('" + CorePermissions.USER_EDIT + "')")
    public ResponseEntity<UserCreated> create(@RequestBody UserCreateRequest req) {
        validate(req);
        UserCreated created = userAdminService.create(req);
        return ResponseEntity.status(HttpStatus.CREATED)
            .cacheControl(CacheControl.noStore())
            .body(created);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('" + CorePermissions.USER_EDIT + "')")
    public UserDetail update(@PathVariable Long id, @RequestBody UserUpdateRequest req) {
        validate(req);
        return userAdminService.update(id, req);
    }

    @PostMapping("/{id}/deactivate")
    @PreAuthorize("hasAuthority('" + CorePermissions.USER_DEACTIVATE + "')")
    public UserDetail deactivate(@PathVariable Long id, @RequestBody DeactivateRequest req) {
        validate(req);
        return userAdminService.deactivate(id, req.reason());
    }

    @PostMapping("/{id}/activate")
    @PreAuthorize("hasAuthority('" + CorePermissions.USER_DEACTIVATE + "')")
    public UserDetail activate(@PathVariable Long id) {
        return userAdminService.activate(id);
    }

    private <T> void validate(T payload) {
        Set<ConstraintViolation<T>> violations = validator.validate(payload);
        if (!violations.isEmpty()) {
            throw new ConstraintViolationException(violations);
        }
    }
}
