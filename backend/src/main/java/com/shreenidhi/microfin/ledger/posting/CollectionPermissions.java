package com.shreenidhi.microfin.ledger.posting;

import com.shreenidhi.microfin.common.security.PermissionDef;
import com.shreenidhi.microfin.common.security.PermissionKind;
import com.shreenidhi.microfin.common.security.RoleLoanType;

/** Permission constants for collection receipts and dues seeded in V12. */
public final class CollectionPermissions {

    @PermissionDef(
        kind = PermissionKind.SCREEN,
        label = "Collection: view receipts and dues",
        loanType = RoleLoanType.BOTH,
        sortOrder = 400,
        scopeApplies = true
    )
    public static final String COLLECTION_VIEW = "collection.view";

    @PermissionDef(
        kind = PermissionKind.SCREEN,
        label = "Collection: record a receipt",
        loanType = RoleLoanType.BOTH,
        sortOrder = 401,
        scopeApplies = true
    )
    public static final String COLLECTION_RECORD = "collection.record";

    @PermissionDef(
        kind = PermissionKind.BUTTON,
        parent = COLLECTION_RECORD,
        label = "Collection: apply to EMI only (skip penalties)",
        loanType = RoleLoanType.BOTH,
        sortOrder = 402,
        scopeApplies = false
    )
    public static final String COLLECTION_EMI_ONLY = "collection.emi_only";

    @PermissionDef(
        kind = PermissionKind.API,
        parent = COLLECTION_RECORD,
        label = "Collection: back-date a receipt within the product limit",
        loanType = RoleLoanType.BOTH,
        sortOrder = 403,
        scopeApplies = false
    )
    public static final String COLLECTION_BACKDATE = "collection.backdate";

    @PermissionDef(
        kind = PermissionKind.API,
        parent = COLLECTION_RECORD,
        label = "Collection: record a receipt collected by another agent",
        loanType = RoleLoanType.BOTH,
        sortOrder = 404,
        scopeApplies = false
    )
    public static final String COLLECTION_RECORD_FOR_OTHER = "collection.record_for_other";

    @PermissionDef(
        kind = PermissionKind.BUTTON,
        parent = COLLECTION_VIEW,
        label = "Collection: send receipt by SMS or WhatsApp",
        loanType = RoleLoanType.BOTH,
        sortOrder = 405,
        scopeApplies = true
    )
    public static final String COLLECTION_RECEIPT_SEND = "collection.receipt.send";

    private CollectionPermissions() {
    }
}
