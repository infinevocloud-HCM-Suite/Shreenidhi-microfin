package com.shreenidhi.microfin.common.security;

import com.shreenidhi.microfin.common.LoanType;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.security.test.context.support.WithSecurityContext;

/** Populates {@link SecurityContextHolder} with a {@link CurrentUser} principal via {@link AccessAuthentications}. */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
@WithSecurityContext(factory = WithCurrentUserSecurityContextFactory.class)
public @interface WithCurrentUser {

    long id() default 100L;

    String username() default "test.user";

    String displayName() default "Test User";

    LoanType loanType() default LoanType.BUSINESS;

    long[] branches() default {1L};

    String[] actions() default {};

    /** Optional per-code scope overrides in {@code "code=SCOPE"} form (default {@code ALL}). */
    String[] scopes() default {};
}
