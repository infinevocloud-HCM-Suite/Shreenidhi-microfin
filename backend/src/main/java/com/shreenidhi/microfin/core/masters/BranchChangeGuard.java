package com.shreenidhi.microfin.core.masters;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.RuleViolation;
import java.util.List;

/**
 * Extension hook implemented by loan modules to block branch narrowing or deactivation
 * when module records (such as open loans or active centres) depend on the branch (T-23 rule 21).
 */
public interface BranchChangeGuard {

    /** Returns rule violations preventing {@code removed} loan type from being dropped from {@code branchId}. */
    default List<RuleViolation> beforeLoanTypeRemoved(Long branchId, LoanType removed) {
        return List.of();
    }

    /** Returns rule violations preventing {@code branchId} from being deactivated. */
    default List<RuleViolation> beforeDeactivate(Long branchId) {
        return List.of();
    }
}
