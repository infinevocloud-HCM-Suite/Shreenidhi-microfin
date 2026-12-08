package com.shreenidhi.microfin_arch_fixtures;

import org.springframework.security.access.annotation.Secured;

/** Negative fixture proving ArchUnit forbids {@code @Secured} / {@code @RolesAllowed}. */
public class SecuredAnnotationFixture {

    @Secured("ROLE_ADMIN")
    public void badMethod() {
    }
}

