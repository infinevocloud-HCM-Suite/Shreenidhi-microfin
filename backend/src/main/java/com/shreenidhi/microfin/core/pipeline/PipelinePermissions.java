package com.shreenidhi.microfin.core.pipeline;

import com.shreenidhi.microfin.common.security.PermissionDef;
import com.shreenidhi.microfin.common.security.PermissionKind;
import com.shreenidhi.microfin.common.security.RoleLoanType;

/** Pipeline permission constants seeded by V4 and verified against {@code sn_core.permission}. */
public final class PipelinePermissions {

    @PermissionDef(
        kind = PermissionKind.API,
        label = "Read the stage list",
        loanType = RoleLoanType.BOTH,
        sortOrder = 600,
        scopeApplies = false
    )
    public static final String PIPELINE_STAGE_VIEW = "pipeline.stage.view";

    @PermissionDef(
        kind = PermissionKind.SCREEN,
        label = "Applications: list and read",
        loanType = RoleLoanType.BOTH,
        sortOrder = 602,
        scopeApplies = true
    )
    public static final String PIPELINE_APPLICATION_VIEW = "pipeline.application.view";

    @PermissionDef(
        kind = PermissionKind.API,
        label = "Read an application's stage history",
        loanType = RoleLoanType.BOTH,
        sortOrder = 605,
        scopeApplies = true
    )
    public static final String PIPELINE_HISTORY_VIEW = "pipeline.history.view";

    @PermissionDef(
        kind = PermissionKind.API,
        label = "Act on stage: Application",
        loanType = RoleLoanType.BOTH,
        sortOrder = 610,
        scopeApplies = true
    )
    public static final String PIPELINE_APPLY_ACT = "pipeline.apply.act";

    @PermissionDef(
        kind = PermissionKind.API,
        label = "Act on stage: Document verification",
        loanType = RoleLoanType.BOTH,
        sortOrder = 620,
        scopeApplies = true
    )
    public static final String PIPELINE_DOCUMENTS_ACT = "pipeline.documents.act";

    @PermissionDef(
        kind = PermissionKind.API,
        label = "Act on stage: Tele-verification",
        loanType = RoleLoanType.BOTH,
        sortOrder = 630,
        scopeApplies = true
    )
    public static final String PIPELINE_TELE_VERIFICATION_ACT = "pipeline.tele_verification.act";

    @PermissionDef(
        kind = PermissionKind.API,
        label = "Act on stage: Processing fee",
        loanType = RoleLoanType.BOTH,
        sortOrder = 640,
        scopeApplies = true
    )
    public static final String PIPELINE_FEE_ACT = "pipeline.fee.act";

    @PermissionDef(
        kind = PermissionKind.API,
        label = "Waive processing fee",
        loanType = RoleLoanType.BOTH,
        sortOrder = 645,
        scopeApplies = true
    )
    public static final String PIPELINE_FEE_WAIVE = "pipeline.fee.waive";

    @PermissionDef(
        kind = PermissionKind.API,
        label = "Act on stage: Shop verification",
        loanType = RoleLoanType.BUSINESS,
        sortOrder = 650,
        scopeApplies = true
    )
    public static final String PIPELINE_SHOP_VERIFICATION_ACT = "pipeline.shop_verification.act";

    @PermissionDef(
        kind = PermissionKind.API,
        label = "Act on stage: Disbursement",
        loanType = RoleLoanType.BOTH,
        sortOrder = 660,
        scopeApplies = true
    )
    public static final String PIPELINE_DISBURSEMENT_ACT = "pipeline.disbursement.act";

    private PipelinePermissions() {
    }
}
