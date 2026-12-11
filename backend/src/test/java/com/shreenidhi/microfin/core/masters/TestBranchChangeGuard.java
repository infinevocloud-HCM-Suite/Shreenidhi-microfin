package com.shreenidhi.microfin.core.masters;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.RuleViolation;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.stereotype.Component;

/** Toggleable {@link BranchChangeGuard} bean for T-23 integration testing (I11). */
@Component
class TestBranchChangeGuard implements BranchChangeGuard {

    static final AtomicBoolean ENABLED = new AtomicBoolean(false);

    @Override
    public List<RuleViolation> beforeLoanTypeRemoved(Long branchId, LoanType removed) {
        if (!ENABLED.get()) {
            return List.of();
        }
        return List.of(new RuleViolation("branchType", "OPEN_LOANS_EXIST", "Open loans exist for " + removed));
    }

    @Override
    public List<RuleViolation> beforeDeactivate(Long branchId) {
        if (!ENABLED.get()) {
            return List.of();
        }
        return List.of(new RuleViolation("branch", "OPEN_LOANS_EXIST", "Branch has open loans"));
    }
}
