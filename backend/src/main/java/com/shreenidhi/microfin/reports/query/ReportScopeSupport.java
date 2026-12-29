package com.shreenidhi.microfin.reports.query;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ForbiddenException;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.security.DataScopes;
import com.shreenidhi.microfin.common.security.ScopeFilter;
import com.shreenidhi.microfin.ledger.posting.LoanOwnership;
import java.time.LocalDate;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Resolves active workspace, data scope, branch constraints, and OWN held loans (T-26 rules 2–3). */
@Component
@RequiredArgsConstructor
public class ReportScopeSupport {

    private final LoanOwnership loanOwnership;

    public ResolvedScope resolveLoanLevel(CurrentUser user, String permissionCode, Long branchId, LocalDate asOf) {
        LoanType loanType = requireWorkspace(user);
        ScopeFilter scope = DataScopes.filter(permissionCode);
        return resolveForScope(loanType, scope, branchId, asOf);
    }

    public ResolvedScope resolveForScope(LoanType loanType, ScopeFilter scope, Long branchId, LocalDate asOf) {
        if (scope.isBranch()) {
            if (branchId != null && !scope.allowsBranch(branchId)) {
                throw new ForbiddenException("SCOPE_NOT_ALLOWED", "Access denied outside branch scope");
            }
            if (scope.branchIds().isEmpty()) {
                return ResolvedScope.empty(loanType, scope);
            }
            Set<Long> branches = branchId != null ? Set.of(branchId) : scope.branchIds();
            return new ResolvedScope(loanType, scope, branches, Set.of(), false);
        }
        if (scope.isOwn()) {
            Set<Long> held = loanOwnership.heldLoanIds(loanType, scope.userId(), asOf);
            if (held.isEmpty()) {
                return ResolvedScope.empty(loanType, scope);
            }
            Set<Long> branches = branchId != null ? Set.of(branchId) : Set.of();
            return new ResolvedScope(loanType, scope, branches, held, false);
        }
        Set<Long> branches = branchId != null ? Set.of(branchId) : Set.of();
        return new ResolvedScope(loanType, scope, branches, Set.of(), false);
    }

    public ResolvedAgentScope resolveAgentEfficiency(
        CurrentUser user,
        String permissionCode,
        Long branchId,
        Long requestedAgentId
    ) {
        LoanType loanType = requireWorkspace(user);
        ScopeFilter scope = DataScopes.filter(permissionCode);
        if (scope.isOwn()) {
            if (requestedAgentId != null && !requestedAgentId.equals(scope.userId())) {
                throw new ForbiddenException("SCOPE_NOT_ALLOWED", "Access denied for another agent");
            }
            Set<Long> branches = branchId != null ? Set.of(branchId) : Set.of();
            return new ResolvedAgentScope(loanType, scope, branches, scope.userId(), false);
        }
        if (scope.isBranch()) {
            if (branchId != null && !scope.allowsBranch(branchId)) {
                throw new ForbiddenException("SCOPE_NOT_ALLOWED", "Access denied outside branch scope");
            }
            if (scope.branchIds().isEmpty()) {
                return new ResolvedAgentScope(loanType, scope, Set.of(), requestedAgentId, true);
            }
            Set<Long> branches = branchId != null ? Set.of(branchId) : scope.branchIds();
            return new ResolvedAgentScope(loanType, scope, branches, requestedAgentId, false);
        }
        Set<Long> branches = branchId != null ? Set.of(branchId) : Set.of();
        return new ResolvedAgentScope(loanType, scope, branches, requestedAgentId, false);
    }

    public static LoanType requireWorkspace(CurrentUser user) {
        if (user == null || user.loanType() == null) {
            throw new ForbiddenException("Active workspace is required");
        }
        return user.loanType();
    }

    public static ScopeFilter systemAllScope(Long userId, Long branchId) {
        if (branchId == null) {
            return new ScopeFilter("SYSTEM", DataScope.ALL, userId, Set.of());
        }
        return new ScopeFilter("SYSTEM", DataScope.BRANCH, userId, Set.of(branchId));
    }

    public record ResolvedScope(
        LoanType loanType,
        ScopeFilter scope,
        Set<Long> branchIds,
        Set<Long> heldLoanIds,
        boolean empty
    ) {
        static ResolvedScope empty(LoanType loanType, ScopeFilter scope) {
            return new ResolvedScope(loanType, scope, Set.of(), Set.of(), true);
        }

        public String loanPredicate(String alias, Map<String, Object> params) {
            StringBuilder sb = new StringBuilder();
            if (!branchIds.isEmpty()) {
                sb.append(" AND ").append(alias).append(".branch_id IN (:scopeBranches)");
                params.put("scopeBranches", branchIds);
            }
            if (scope.isOwn()) {
                sb.append(" AND ").append(alias).append(".id IN (:scopeHeldLoanIds)");
                params.put("scopeHeldLoanIds", heldLoanIds);
            }
            return sb.toString();
        }
    }

    public record ResolvedAgentScope(
        LoanType loanType,
        ScopeFilter scope,
        Set<Long> branchIds,
        Long agentId,
        boolean empty
    ) {
        public String loanBranchPredicate(String alias, Map<String, Object> params) {
            if (branchIds.isEmpty()) {
                return "";
            }
            params.put("scopeBranches", branchIds);
            return " AND " + alias + ".branch_id IN (:scopeBranches)";
        }
    }
}
