package com.shreenidhi.microfin.business.agents;

import com.shreenidhi.microfin.core.identity.StaffReadService;
import com.shreenidhi.microfin.core.identity.StaffReadService.StaffRef;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Checks and lists staff members eligible to hold business loans in a branch (rule 3). */
@Component
@RequiredArgsConstructor
public class AgentEligibility {

    private final StaffReadService staffReadService;

    public boolean isEligible(Long userId, Long branchId) {
        return staffReadService.holdsPermissionInBranch(userId, AgentAssignmentPermissions.HOLD, branchId);
    }

    public List<StaffRef> eligibleAgents(Long branchId) {
        return staffReadService.activeHoldersInBranch(AgentAssignmentPermissions.HOLD, branchId);
    }
}
