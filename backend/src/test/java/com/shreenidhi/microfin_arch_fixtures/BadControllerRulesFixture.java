package com.shreenidhi.microfin_arch_fixtures;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/** Negative fixtures proving ArchUnit forbids {@code @RequestHeader} and role-based {@code @PreAuthorize}. */
@RestController
public class BadControllerRulesFixture {

    @GetMapping("/fixture/role")
    @PreAuthorize("hasRole('ADMIN')")
    public String byRole(@RequestHeader("X-Loan-Type") String loanType) {
        return loanType;
    }
}

