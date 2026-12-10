package com.shreenidhi.microfin.core.identity;

import com.shreenidhi.microfin.common.error.RuleViolation;
import java.util.List;

/**
 * Extension point for loan modules (business/group) to block unsafe branch unlinks or user deactivation
 * when a staff member still holds active responsibilities (T-24 rule 27).
 */
public interface UserAccessChangeGuard {

    List<RuleViolation> beforeBranchRemoved(Long userId, Long branchId);

    List<RuleViolation> beforeDeactivate(Long userId);
}

