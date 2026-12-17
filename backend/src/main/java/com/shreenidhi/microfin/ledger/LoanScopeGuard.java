package com.shreenidhi.microfin.ledger;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ForbiddenException;
import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.security.ScopeFilter;
import com.shreenidhi.microfin.ledger.domain.LoanAccountBase;
import com.shreenidhi.microfin.ledger.posting.LoanOwnership;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Shared data-scope resolution and loan-level ownership guard for ledger query and command services. */
@Component
@RequiredArgsConstructor
public class LoanScopeGuard {

    private final LoanOwnership loanOwnership;

    public ScopeFilter resolveScope(CurrentUser user, String permissionCode) {
        DataScope scope = user.scopeOf(permissionCode)
            .orElseThrow(() -> new ForbiddenException("Missing permission: " + permissionCode));
        return new ScopeFilter(permissionCode, scope, user.userId(), user.branchIds());
    }

    public void assertLoanInScope(ScopeFilter scope, LoanType loanType, LoanAccountBase loan, LocalDate on) {
        if (!isLoanInScope(scope, loanType, loan, on)) {
            throw new NotFoundException("Loan", loan.getId());
        }
    }

    public boolean isLoanInScope(ScopeFilter scope, LoanType loanType, LoanAccountBase loan, LocalDate on) {
        if (scope.isAll()) {
            return true;
        }
        if (scope.isBranch()) {
            return scope.allowsBranch(loan.getBranchId());
        }
        return loanOwnership.holds(loanType, loan.getId(), scope.userId(), on);
    }
}
