package com.shreenidhi.microfin.business.customers;

import com.shreenidhi.microfin.common.security.PermissionDef;
import com.shreenidhi.microfin.common.security.PermissionKind;
import com.shreenidhi.microfin.common.security.RoleLoanType;

/** Permission catalogue constants for business customer master and profile. */
public final class CustomerPermissions {

    @PermissionDef(
        kind = PermissionKind.SCREEN,
        label = "Customers: list, profile and files",
        loanType = RoleLoanType.BUSINESS,
        sortOrder = 300,
        scopeApplies = true
    )
    public static final String VIEW = "customer.view";

    @PermissionDef(
        kind = PermissionKind.BUTTON,
        label = "Customers: add a customer",
        loanType = RoleLoanType.BUSINESS,
        parent = VIEW,
        sortOrder = 301,
        scopeApplies = true
    )
    public static final String CREATE = "customer.create";

    @PermissionDef(
        kind = PermissionKind.BUTTON,
        label = "Customers: edit contact, address, business; upload and remove files",
        loanType = RoleLoanType.BUSINESS,
        parent = VIEW,
        sortOrder = 302,
        scopeApplies = true
    )
    public static final String EDIT = "customer.edit";

    @PermissionDef(
        kind = PermissionKind.BUTTON,
        label = "Customers: change name, date of birth, Aadhaar, phone, PAN",
        loanType = RoleLoanType.BUSINESS,
        parent = VIEW,
        sortOrder = 303,
        scopeApplies = true
    )
    public static final String EDIT_IDENTITY = "customer.edit_identity";

    @PermissionDef(
        kind = PermissionKind.BUTTON,
        label = "Customers: set active, inactive or blacklisted",
        loanType = RoleLoanType.BUSINESS,
        parent = VIEW,
        sortOrder = 304,
        scopeApplies = true
    )
    public static final String STATUS = "customer.status";

    @PermissionDef(
        kind = PermissionKind.BUTTON,
        label = "Customers: see full Aadhaar and PAN",
        loanType = RoleLoanType.BUSINESS,
        parent = VIEW,
        sortOrder = 305,
        scopeApplies = false
    )
    public static final String VIEW_FULL_ID = "customer.view_full_id";

    @PermissionDef(
        kind = PermissionKind.API,
        label = "Customers: look up by Aadhaar or phone (all branches)",
        loanType = RoleLoanType.BUSINESS,
        sortOrder = 307,
        scopeApplies = false
    )
    public static final String LOOKUP = "customer.lookup";

    private CustomerPermissions() {
    }
}
