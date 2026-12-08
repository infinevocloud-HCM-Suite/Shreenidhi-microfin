package com.shreenidhi.microfin.common.security;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Declares a permission catalogue entry on a {@code public static final String} constant. */
@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
public @interface PermissionDef {

    PermissionKind kind();

    String label();

    RoleLoanType loanType();

    String parent() default "";

    int sortOrder();

    boolean scopeApplies() default false;
}

