package com.shreenidhi.microfin.business.agents;

import com.shreenidhi.microfin.business.agents.api.AgentSummary;
import com.shreenidhi.microfin.business.agents.api.AssignmentHistoryRow;
import com.shreenidhi.microfin.business.agents.api.AssignmentLoanRow;
import com.shreenidhi.microfin.business.agents.api.EligibleAgent;
import com.shreenidhi.microfin.business.agents.domain.AgentLoanAssignment;
import com.shreenidhi.microfin.business.agents.domain.AgentLoanAssignmentRepository;
import com.shreenidhi.microfin.business.agents.domain.AgentLoanAssignmentRepository.AgentCountRow;
import com.shreenidhi.microfin.business.agents.domain.AssignmentKind;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ForbiddenException;
import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.common.security.DataScopes;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.common.security.ScopeFilter;
import com.shreenidhi.microfin.common.security.ScopeSpecifications;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.identity.StaffReadService;
import com.shreenidhi.microfin.core.identity.StaffReadService.StaffRef;
import com.shreenidhi.microfin.core.masters.BranchReadService;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccount;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccountRepository;
import com.shreenidhi.microfin.ledger.posting.BorrowerNamePort;
import com.shreenidhi.microfin.ledger.posting.LoanOwnership;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Read-only query service for agent allocation screens and APIs. */
@Service
@RequiredArgsConstructor
public class AgentAssignmentQueryService {

    private static final int MAX_PAGE_SIZE = 200;
    private static final Set<String> VALID_FILTERS = Set.of("ALL", "ASSIGNED", "UNASSIGNED", "TEMPORARY");

    private final AgentLoanAssignmentRepository assignmentRepository;
    private final BusinessLoanAccountRepository loanRepository;
    private final AgentEligibility agentEligibility;
    private final StaffReadService staffReadService;
    private final BranchReadService branchReadService;
    private final BorrowerNamePort borrowerNamePort;
    private final LoanOwnership loanOwnership;
    private final Clock clock;

    @Transactional(readOnly = true)
    public List<AgentSummary> listAgents(Long branchId) {
        ScopeFilter scope = DataScopes.filter(AgentAssignmentPermissions.VIEW);
        if (branchId != null) {
            scope.assertBranch(branchId);
            scope = scope.narrowToBranch(branchId);
        }

        if (scope.isOwn()) {
            return ownAgentSummary(scope);
        }

        List<Long> branchIds = scope.isAll()
            ? branchReadService.activeBranchIds(List.of(RoleLoanType.BUSINESS, RoleLoanType.BOTH))
            : List.copyOf(scope.branchIds());
        if (branchIds.isEmpty()) {
            return List.of();
        }

        Map<Long, String> branchNamesById = branchReadService.namesOf(branchIds);
        Map<Long, String> agentNames = new LinkedHashMap<>();
        Map<Long, List<String>> agentBranches = new HashMap<>();

        for (Long bId : branchIds) {
            String bName = branchNamesById.getOrDefault(bId, "");
            for (StaffRef ref : agentEligibility.eligibleAgents(bId)) {
                agentNames.putIfAbsent(ref.id(), ref.displayName());
                agentBranches.computeIfAbsent(ref.id(), k -> new ArrayList<>());
                if (!bName.isBlank() && !agentBranches.get(ref.id()).contains(bName)) {
                    agentBranches.get(ref.id()).add(bName);
                }
            }
        }

        if (agentNames.isEmpty()) {
            return List.of();
        }

        Map<Long, AgentCountRow> counts = new HashMap<>();
        for (AgentCountRow row : assignmentRepository.countOpenByAgentInBranches(branchIds)) {
            counts.put(row.getAgentUserId(), row);
        }

        return agentNames.entrySet().stream()
            .map(e -> {
                AgentCountRow c = counts.get(e.getKey());
                return new AgentSummary(
                    e.getKey(),
                    e.getValue(),
                    List.copyOf(agentBranches.getOrDefault(e.getKey(), List.of())),
                    c == null ? 0L : c.getHeldCount(),
                    c == null ? 0L : c.getTemporaryCount()
                );
            })
            .sorted(Comparator.comparing(AgentSummary::name, String.CASE_INSENSITIVE_ORDER)
                .thenComparing(AgentSummary::userId))
            .toList();
    }

    @Transactional(readOnly = true)
    public Page<AssignmentLoanRow> listLoans(
        Long branchId,
        Long agentUserId,
        String filter,
        String q,
        int page,
        int size
    ) {
        ScopeFilter scope = DataScopes.filter(AgentAssignmentPermissions.VIEW);
        if (branchId != null) {
            scope.assertBranch(branchId);
            scope = scope.narrowToBranch(branchId);
        }

        String normalizedFilter = (filter == null || filter.isBlank())
            ? "ALL"
            : filter.trim().toUpperCase(Locale.ROOT);
        if (!VALID_FILTERS.contains(normalizedFilter)) {
            throw new RuleViolationException("INVALID_FILTER", "Unsupported filter: " + filter);
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new RuleViolationException("INVALID_PAGE_SIZE", "Page size must be between 1 and " + MAX_PAGE_SIZE);
        }

        LocalDate today = AppTime.today(clock);
        Specification<BusinessLoanAccount> spec = ScopeSpecifications.of(
            scope, "branchId", f -> BusinessOwnLoans.spec(f, today));
        spec = spec.and((root, query, cb) -> root.get("status").in(AgentAssignmentService.ASSIGNABLE_STATUSES));

        if (agentUserId != null) {
            spec = spec.and(hasOpenAssignmentForAgent(agentUserId));
        }
        switch (normalizedFilter) {
            case "ASSIGNED" -> spec = spec.and(hasOpenAssignment(null));
            case "UNASSIGNED" -> spec = spec.and(Specification.not(hasOpenAssignment(null)));
            case "TEMPORARY" -> spec = spec.and(hasOpenAssignment(AssignmentKind.TEMPORARY));
            default -> { }
        }
        if (q != null && !q.isBlank()) {
            String like = "%" + q.trim().toLowerCase(Locale.ROOT) + "%";
            spec = spec.and((root, query, cb) -> cb.like(cb.lower(root.get("loanNumber")), like));
        }

        Page<BusinessLoanAccount> loanPage = loanRepository.findAll(
            spec,
            PageRequest.of(Math.max(0, page), size, Sort.by(Sort.Order.asc("loanNumber"), Sort.Order.asc("id")))
        );

        List<Long> loanIds = loanPage.getContent().stream().map(BusinessLoanAccount::getId).toList();
        if (loanIds.isEmpty()) {
            return loanPage.map(l -> null);
        }

        Map<Long, AgentLoanAssignment> openByLoan = new HashMap<>();
        Set<Long> userIds = new HashSet<>();
        Set<Long> branchIds = new HashSet<>();
        Set<Long> borrowerIds = new HashSet<>();
        for (AgentLoanAssignment a : assignmentRepository.findOpenByLoanIdIn(loanIds)) {
            openByLoan.put(a.getLoanId(), a);
            userIds.add(a.getAgentUserId());
            if (a.getRevertToAgentUserId() != null) {
                userIds.add(a.getRevertToAgentUserId());
            }
        }
        for (BusinessLoanAccount l : loanPage.getContent()) {
            branchIds.add(l.getBranchId());
            borrowerIds.add(l.getBorrowerId());
        }

        Map<Long, String> userNames = staffReadService.displayNames(userIds);
        Map<Long, String> branchNames = branchReadService.namesOf(branchIds);
        Map<Long, String> borrowerNames = borrowerNamePort.namesOf(LoanType.BUSINESS, borrowerIds);

        return loanPage.map(loan -> {
            AgentLoanAssignment open = openByLoan.get(loan.getId());
            String borrowerName = borrowerNames.getOrDefault(loan.getBorrowerId(), "");
            return new AssignmentLoanRow(
                loan.getId(),
                loan.getLoanNumber(),
                borrowerName,
                loan.getBranchId(),
                branchNames.getOrDefault(loan.getBranchId(), ""),
                loan.getStatus(),
                loan.getInstalmentAmount(),
                loan.getCachedOutstanding(),
                open == null ? null : open.getAgentUserId(),
                open == null ? null : userNames.get(open.getAgentUserId()),
                open == null ? null : open.getKind(),
                open == null ? null : open.getStartDate(),
                open == null ? null : open.getPlannedEndDate(),
                open == null ? null : open.getRevertToAgentUserId(),
                open == null || open.getRevertToAgentUserId() == null
                    ? null
                    : userNames.get(open.getRevertToAgentUserId())
            );
        });
    }

    @Transactional(readOnly = true)
    public List<AssignmentHistoryRow> history(Long loanId) {
        ScopeFilter scope = DataScopes.filter(AgentAssignmentPermissions.VIEW);
        BusinessLoanAccount loan = loanRepository.findById(loanId)
            .orElseThrow(() -> new NotFoundException("Loan not found: " + loanId));
        scope.assertBranch(loan.getBranchId());

        if (scope.isOwn() && !loanOwnership.holds(LoanType.BUSINESS, loanId, scope.userId(), AppTime.today(clock))) {
            throw new ForbiddenException("Access denied outside own loans");
        }

        List<AgentLoanAssignment> rows = assignmentRepository.findByLoanIdOrderByStartDateDescIdDesc(loanId);
        Set<Long> userIds = new HashSet<>();
        for (AgentLoanAssignment row : rows) {
            userIds.add(row.getAgentUserId());
            if (row.getRevertToAgentUserId() != null) {
                userIds.add(row.getRevertToAgentUserId());
            }
            if (row.getCreatedBy() != null) {
                userIds.add(row.getCreatedBy());
            }
            if (row.getEndedBy() != null) {
                userIds.add(row.getEndedBy());
            }
        }
        Map<Long, String> names = staffReadService.displayNames(userIds);

        return rows.stream()
            .map(r -> new AssignmentHistoryRow(
                r.getId(),
                r.getAgentUserId(),
                names.getOrDefault(r.getAgentUserId(), ""),
                r.getKind(),
                r.getStartDate(),
                r.getEndDate(),
                r.getPlannedEndDate(),
                r.getRevertToAgentUserId() == null ? null : names.get(r.getRevertToAgentUserId()),
                r.getReason(),
                names.getOrDefault(r.getCreatedBy(), ""),
                r.getCreatedAt(),
                r.getEndedBy() == null ? null : names.get(r.getEndedBy()),
                r.getEndedAt(),
                r.getEndReason()
            ))
            .toList();
    }

    @Transactional(readOnly = true)
    public List<EligibleAgent> eligibleAgents(Long loanId, Long branchId) {
        ScopeFilter scope = DataScopes.filter(AgentAssignmentPermissions.MANAGE);
        if (scope.isOwn()) {
            throw new ForbiddenException("SCOPE_NOT_ALLOWED", "OWN scope cannot manage agent assignments");
        }
        if ((loanId == null) == (branchId == null)) {
            throw new RuleViolationException("INVALID_QUERY", "Provide exactly one of loanId or branchId");
        }
        Long targetBranchId = branchId;
        if (loanId != null) {
            BusinessLoanAccount loan = loanRepository.findById(loanId)
                .orElseThrow(() -> new NotFoundException("Loan not found: " + loanId));
            targetBranchId = loan.getBranchId();
        }
        scope.assertBranch(targetBranchId);

        List<StaffRef> refs = agentEligibility.eligibleAgents(targetBranchId);
        if (refs.isEmpty()) {
            return List.of();
        }
        List<Long> userIds = refs.stream().map(StaffRef::id).toList();
        Map<Long, Long> heldCounts = new HashMap<>();
        for (AgentCountRow row : assignmentRepository.countOpenInBranchForAgents(targetBranchId, userIds)) {
            heldCounts.put(row.getAgentUserId(), row.getHeldCount());
        }
        return refs.stream()
            .map(r -> new EligibleAgent(r.id(), r.displayName(), heldCounts.getOrDefault(r.id(), 0L)))
            .toList();
    }

    private List<AgentSummary> ownAgentSummary(ScopeFilter scope) {
        List<Long> heldBranchIds = scope.branchIds().stream()
            .filter(bId -> agentEligibility.isEligible(scope.userId(), bId))
            .toList();
        if (heldBranchIds.isEmpty()) {
            return List.of();
        }
        Map<Long, String> branchNames = branchReadService.namesOf(heldBranchIds);
        List<String> namesList = heldBranchIds.stream()
            .map(branchNames::get)
            .filter(n -> n != null && !n.isBlank())
            .toList();
        String userName = staffReadService.displayNames(List.of(scope.userId())).getOrDefault(scope.userId(), "");
        long held = 0;
        long temp = 0;
        for (AgentCountRow row : assignmentRepository.countOpenByAgentInBranches(heldBranchIds)) {
            if (row.getAgentUserId().equals(scope.userId())) {
                held = row.getHeldCount();
                temp = row.getTemporaryCount();
                break;
            }
        }
        return List.of(new AgentSummary(scope.userId(), userName, namesList, held, temp));
    }

    private static Specification<BusinessLoanAccount> hasOpenAssignment(AssignmentKind kind) {
        return (root, query, cb) -> {
            Subquery<Long> sub = query.subquery(Long.class);
            Root<AgentLoanAssignment> a = sub.from(AgentLoanAssignment.class);
            sub.select(cb.literal(1L));
            if (kind == null) {
                sub.where(cb.equal(a.get("loanId"), root.get("id")), cb.isNull(a.get("endedAt")));
            } else {
                sub.where(
                    cb.equal(a.get("loanId"), root.get("id")),
                    cb.isNull(a.get("endedAt")),
                    cb.equal(a.get("kind"), kind)
                );
            }
            return cb.exists(sub);
        };
    }

    private static Specification<BusinessLoanAccount> hasOpenAssignmentForAgent(Long agentUserId) {
        return (root, query, cb) -> {
            Subquery<Long> sub = query.subquery(Long.class);
            Root<AgentLoanAssignment> a = sub.from(AgentLoanAssignment.class);
            sub.select(cb.literal(1L));
            sub.where(
                cb.equal(a.get("loanId"), root.get("id")),
                cb.isNull(a.get("endedAt")),
                cb.equal(a.get("agentUserId"), agentUserId)
            );
            return cb.exists(sub);
        };
    }
}
