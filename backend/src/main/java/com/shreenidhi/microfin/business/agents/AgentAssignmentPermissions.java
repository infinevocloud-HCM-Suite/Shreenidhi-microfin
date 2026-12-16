package com.shreenidhi.microfin.business.agents;

import com.shreenidhi.microfin.common.security.PermissionDef;
import com.shreenidhi.microfin.common.security.PermissionKind;
import com.shreenidhi.microfin.common.security.RoleLoanType;

/** Permission constants for business agent-to-loan assignment seeded in V16. */
public final class AgentAssignmentPermissions {

    @PermissionDef(
        kind = PermissionKind.SCREEN,
        label = "Agent allocation: view agents, loans and history",
        loanType = RoleLoanType.BUSINESS,
        sortOrder = 420,
        scopeApplies = true
    )
    public static final String VIEW = "agent_assignment.view";

    @PermissionDef(
        kind = PermissionKind.BUTTON,
        parent = VIEW,
        label = "Agent allocation: assign, move, remove, end cover",
        loanType = RoleLoanType.BUSINESS,
        sortOrder = 421,
        scopeApplies = true
    )
    public static final String MANAGE = "agent_assignment.manage";

    @PermissionDef(
        kind = PermissionKind.API,
        label = "Agent allocation: can hold loans (field agent)",
        loanType = RoleLoanType.BUSINESS,
        sortOrder = 423,
        scopeApplies = false
    )
    public static final String HOLD = "agent_assignment.hold";

    private AgentAssignmentPermissions() {
    }
}
