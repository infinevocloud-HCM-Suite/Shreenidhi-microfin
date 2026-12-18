package com.shreenidhi.microfin.core.menu.api;

import com.shreenidhi.microfin.core.identity.CorePermissions;
import com.shreenidhi.microfin.core.menu.RolePhoneBarService;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Admin endpoints for viewing and replacing a role's phone bottom-bar shortcuts (T-06 §7). */
@RestController
@RequestMapping("/api/roles/{id}/phone-bar")
@RequiredArgsConstructor
public class RolePhoneBarController {

    private final RolePhoneBarService rolePhoneBarService;
    private final Validator validator;

    @GetMapping
    @PreAuthorize("hasAuthority('" + CorePermissions.ROLE_VIEW + "')")
    public RolePhoneBarView get(@PathVariable Long id) {
        return rolePhoneBarService.get(id);
    }

    @PutMapping
    @PreAuthorize("hasAuthority('" + CorePermissions.ROLE_EDIT + "')")
    public RolePhoneBarView replace(@PathVariable Long id, @RequestBody PhoneBarRequest req) {
        validate(req);
        return rolePhoneBarService.replace(id, req.itemKeys());
    }

    private void validate(PhoneBarRequest req) {
        Set<ConstraintViolation<PhoneBarRequest>> violations = validator.validate(req);
        if (!violations.isEmpty()) {
            throw new ConstraintViolationException(violations);
        }
    }
}
