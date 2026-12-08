package com.shreenidhi.microfin_arch_fixtures;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Negative fixture proving ArchUnit forbids role names in a class-level {@code @PreAuthorize}. */
@RestController
@PreAuthorize("hasAnyRole('ADMIN', 'MANAGER')")
public class ClassLevelRoleFixture {

    @GetMapping("/fixture/class-role")
    public String byClassRole() {
        return "x";
    }
}
