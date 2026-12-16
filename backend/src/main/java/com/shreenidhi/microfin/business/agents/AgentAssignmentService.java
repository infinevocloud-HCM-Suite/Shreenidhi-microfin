package com.shreenidhi.microfin.business.agents;

import com.shreenidhi.microfin.business.agents.api.AssignRequest;
import com.shreenidhi.microfin.business.agents.api.AssignmentLoanRow;
import com.shreenidhi.microfin.business.agents.api.BatchResult;
import com.shreenidhi.microfin.business.agents.api.EndCoverRequest;
import com.shreenidhi.microfin.business.agents.api.MoveRequest;
import com.shreenidhi.microfin.business.agents.api.RemoveRequest;
import com.shreenidhi.microfin.business.agents.domain.AgentLoanAssignment;
import com.shreenidhi.microfin.business.agents.domain.AgentLoanAssignmentRepository;
import com.shreenidhi.microfin.business.agents.domain.AssignmentEndReason;
import com.shreenidhi.microfin.business.agents.domain.AssignmentKind;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ConflictException;
import com.shreenidhi.microfin.common.error.ForbiddenException;
import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.common.security.CurrentUsers;
import com.shreenidhi.microfin.common.security.DataScopes;
import com.shreenidhi.microfin.common.security.ScopeFilter;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.audit.AuditEvent;
import com.shreenidhi.microfin.core.audit.AuditLogService;
import com.shreenidhi.microfin.core.audit.domain.AuditAction;
import com.shreenidhi.microfin.core.identity.StaffReadService;
import com.shreenidhi.microfin.core.masters.BranchReadService;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccount;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccountRepository;
import com.shreenidhi.microfin.ledger.posting.BorrowerNamePort;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Core transactional service for business agent-to-loan assignment (rules 1–13, 15, 19–21). */
@Slf4j
@Service
@RequiredArgsConstructor
public class AgentAssignmentService {

    static final int MAX_BATCH_SIZE = 500;
    static final Set<LoanStatus> ASSIGNABLE_STATUSES = EnumSet.of(
        LoanStatus.ACTIVE, LoanStatus.OVERDUE, LoanStatus.NPA, LoanStatus.WRITTEN_OFF);

    private final AgentLoanAssignmentRepository assignmentRepository;
    private final BusinessLoanAccountRepository loanRepository;
    private final AgentEligibility agentEligibility;
    private final StaffReadService staffReadService;
    private final BranchReadService branchReadService;
    private final BorrowerNamePort borrowerNamePort;
    private final AuditLogService auditLogService;
    private final Clock clock;

    @Transactional
    public BatchResult assign(AssignRequest req) {
        ScopeFilter scope = requireManageScope();
        LocalDate today = AppTime.today(clock);
        validateKindAndDate(req.kind(), req.plannedEndDate(), today);
        requireAgent(req.agentUserId());
        List<Long> ids = validateBatchIds(req.loanIds());

        List<BusinessLoanAccount> loans = lockAndCheckLoans(ids, scope);
        Map<Long, AgentLoanAssignment> openByLoan = mapOpenByLoan(ids);

        for (BusinessLoanAccount loan : loans) {
            if (openByLoan.containsKey(loan.getId())) {
                throw new ConflictException("ALREADY_ASSIGNED", "Loan already assigned; use Move");
            }
            requireEligible(req.agentUserId(), loan.getBranchId());
        }

        List<AgentLoanAssignment> toSave = new ArrayList<>(loans.size());
        for (BusinessLoanAccount loan : loans) {
            AgentLoanAssignment row = new AgentLoanAssignment();
            row.setLoanId(loan.getId());
            row.setAgentUserId(req.agentUserId());
            row.setKind(req.kind());
            row.setStartDate(today);
            row.setPlannedEndDate(req.kind() == AssignmentKind.TEMPORARY ? req.plannedEndDate() : null);
            row.setReason(trimReason(req.reason()));
            toSave.add(row);
        }

        saveAllHandlingOpenConflict(toSave);
        recordAudit("AGENT_ASSIGNMENT_ASSIGN", AuditAction.INSERT, ids, loans.size(), 0, req.reason());
        return new BatchResult(loans.size(), List.of());
    }

    @Transactional
    public BatchResult move(MoveRequest req) {
        ScopeFilter scope = requireManageScope();
        LocalDate today = AppTime.today(clock);
        LocalDateTime now = AppTime.now(clock);
        validateKindAndDate(req.kind(), req.plannedEndDate(), today);
        requireAgent(req.toAgentUserId());

        boolean hasLoanIds = req.loanIds() != null && !req.loanIds().isEmpty();
        boolean hasFromAgent = req.fromAgentUserId() != null;
        if (hasLoanIds == hasFromAgent) {
            throw new RuleViolationException("INVALID_MOVE_REQUEST",
                "Provide either loanIds or fromAgentUserId, not both");
        }

        List<Long> ids;
        if (hasFromAgent) {
            List<AgentLoanAssignment> openRows = scope.isAll()
                ? assignmentRepository.findOpenByAgentAssignable(req.fromAgentUserId(), ASSIGNABLE_STATUSES)
                : assignmentRepository.findOpenByAgentInBranchesAssignable(
                    req.fromAgentUserId(), scope.branchParam(), ASSIGNABLE_STATUSES);
            if (openRows.isEmpty()) {
                return new BatchResult(0, List.of());
            }
            ids = validateBatchIds(openRows.stream().map(AgentLoanAssignment::getLoanId).toList());
        } else {
            ids = validateBatchIds(req.loanIds());
        }

        List<BusinessLoanAccount> loans = lockAndCheckLoans(ids, scope);
        Map<Long, AgentLoanAssignment> openByLoan = mapOpenByLoan(ids);

        for (BusinessLoanAccount loan : loans) {
            AgentLoanAssignment current = openByLoan.get(loan.getId());
            if (current == null) {
                throw new RuleViolationException("NOT_ASSIGNED", "Loan " + loan.getId() + " has no current agent");
            }
            if (current.getAgentUserId().equals(req.toAgentUserId())) {
                throw new RuleViolationException("SAME_AGENT", "Loan " + loan.getId() + " is already with this agent");
            }
            requireEligible(req.toAgentUserId(), loan.getBranchId());
        }

        Long actorId = CurrentUsers.require().userId();
        List<AgentLoanAssignment> newRows = new ArrayList<>(loans.size());
        for (BusinessLoanAccount loan : loans) {
            AgentLoanAssignment current = openByLoan.get(loan.getId());
            current.close(today.minusDays(1), actorId, now, AssignmentEndReason.MOVED);

            AgentLoanAssignment next = new AgentLoanAssignment();
            next.setLoanId(loan.getId());
            next.setAgentUserId(req.toAgentUserId());
            next.setKind(req.kind());
            next.setStartDate(today);
            next.setPlannedEndDate(req.kind() == AssignmentKind.TEMPORARY ? req.plannedEndDate() : null);
            next.setRevertToAgentUserId(req.kind() == AssignmentKind.TEMPORARY ? resolveRevertTarget(current) : null);
            next.setReason(trimReason(req.reason()));
            newRows.add(next);
        }

        assignmentRepository.flush();
        saveAllHandlingOpenConflict(newRows);
        recordAudit("AGENT_ASSIGNMENT_MOVE", AuditAction.UPDATE, ids, loans.size(), 0, req.reason());
        return new BatchResult(loans.size(), List.of());
    }

    @Transactional
    public BatchResult remove(RemoveRequest req) {
        ScopeFilter scope = requireManageScope();
        LocalDate today = AppTime.today(clock);
        LocalDateTime now = AppTime.now(clock);
        List<Long> ids = validateBatchIds(req.loanIds());

        List<BusinessLoanAccount> loans = lockAndCheckLoans(ids, scope);
        Map<Long, AgentLoanAssignment> openByLoan = mapOpenByLoan(ids);

        Long actorId = CurrentUsers.require().userId();
        int processed = 0;
        List<Long> notAssigned = new ArrayList<>();
        for (BusinessLoanAccount loan : loans) {
            AgentLoanAssignment current = openByLoan.get(loan.getId());
            if (current == null) {
                notAssigned.add(loan.getId());
            } else {
                current.close(today.minusDays(1), actorId, now, AssignmentEndReason.REMOVED);
                processed++;
            }
        }
        assignmentRepository.flush();
        recordAudit("AGENT_ASSIGNMENT_REMOVE", AuditAction.UPDATE, ids, processed, notAssigned.size(), req.reason());
        return new BatchResult(processed, notAssigned);
    }

    @Transactional
    public AssignmentLoanRow endCover(Long loanId, EndCoverRequest req) {
        ScopeFilter scope = requireManageScope();
        LocalDate today = AppTime.today(clock);
        LocalDateTime now = AppTime.now(clock);

        BusinessLoanAccount loan = loanRepository.lockById(loanId)
            .orElseThrow(() -> new NotFoundException("Loan not found: " + loanId));
        scope.assertBranch(loan.getBranchId());
        if (!ASSIGNABLE_STATUSES.contains(loan.getStatus())) {
            throw new RuleViolationException("LOAN_NOT_ACTIVE",
                "Loan " + loan.getLoanNumber() + " is " + loan.getStatus() + " and cannot be assigned");
        }

        AgentLoanAssignment current = assignmentRepository.findOpenByLoanId(loanId).orElse(null);
        if (current == null || current.getKind() != AssignmentKind.TEMPORARY) {
            throw new RuleViolationException("NOT_A_COVER", "Loan does not have an active temporary cover");
        }

        Long actorId = CurrentUsers.require().userId();
        current.close(today.minusDays(1), actorId, now, AssignmentEndReason.COVER_ENDED);
        assignmentRepository.flush();

        AgentLoanAssignment reverted = null;
        Long revertTo = current.getRevertToAgentUserId();
        if (revertTo != null && agentEligibility.isEligible(revertTo, loan.getBranchId())) {
            reverted = new AgentLoanAssignment();
            reverted.setLoanId(loan.getId());
            reverted.setAgentUserId(revertTo);
            reverted.setKind(AssignmentKind.PERMANENT);
            reverted.setStartDate(today);
            reverted.setReason("Cover ended");
            reverted = saveHandlingOpenConflict(reverted);
        } else {
            log.warn("agent-cover-end loan={} revertTo={} sent to pool", loan.getId(), revertTo);
        }

        recordAudit("AGENT_ASSIGNMENT_END_COVER", AuditAction.UPDATE, List.of(loanId), 1, 0,
            req == null ? null : req.reason());

        return toLoanRow(loan, reverted);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void assignAtDisbursement(Long loanId, Long agentUserId, LocalDate disbursedOn) {
        BusinessLoanAccount loan = loanRepository.lockById(loanId)
            .orElseThrow(() -> new NotFoundException("Loan not found: " + loanId));
        requireEligible(agentUserId, loan.getBranchId());
        if (assignmentRepository.findOpenByLoanId(loanId).isPresent()) {
            throw new ConflictException("ALREADY_ASSIGNED", "Loan already has an active assignment");
        }
        AgentLoanAssignment row = new AgentLoanAssignment();
        row.setLoanId(loanId);
        row.setAgentUserId(agentUserId);
        row.setKind(AssignmentKind.PERMANENT);
        row.setStartDate(disbursedOn.plusDays(1));
        row.setReason("Disbursement");
        saveHandlingOpenConflict(row);
    }

    @Transactional(readOnly = true)
    public Optional<Long> suggestAgent(Long borrowerId, Long branchId) {
        return loanRepository.findFirstByBorrowerIdAndBranchIdOrderByDisbursedOnDescIdDesc(borrowerId, branchId)
            .flatMap(loan -> assignmentRepository.findOpenByLoanId(loan.getId()))
            .map(AgentLoanAssignment::getAgentUserId)
            .filter(agentId -> agentEligibility.isEligible(agentId, branchId));
    }

    @Transactional
    public void endOnClose(Long loanId, LocalDate closedOn) {
        assignmentRepository.findOpenByLoanId(loanId).ifPresent(open -> {
            Long actorId = CurrentUsers.find().map(u -> u.userId()).orElse(SystemUser.ID);
            open.close(closedOn, actorId, AppTime.now(clock), AssignmentEndReason.LOAN_CLOSED);
            assignmentRepository.save(open);
        });
    }

    @Transactional(readOnly = true)
    public Optional<Long> agentOn(Long loanId, LocalDate onDate) {
        return assignmentRepository.findCovering(loanId, onDate).stream()
            .findFirst()
            .map(AgentLoanAssignment::getAgentUserId);
    }

    private ScopeFilter requireManageScope() {
        ScopeFilter scope = DataScopes.filter(AgentAssignmentPermissions.MANAGE);
        if (scope.isOwn()) {
            throw new ForbiddenException("SCOPE_NOT_ALLOWED", "OWN scope cannot manage agent assignments");
        }
        return scope;
    }

    // Required-field checks live here, not in bean validation: @Valid would answer 400 before @PreAuthorize can answer 403.
    private static void requireAgent(Long agentUserId) {
        if (agentUserId == null) {
            throw new RuleViolationException("AGENT_NOT_ELIGIBLE", "An agent is required");
        }
    }

    private static void validateKindAndDate(AssignmentKind kind, LocalDate plannedEndDate, LocalDate today) {
        if (kind == null) {
            throw new RuleViolationException("KIND_REQUIRED", "Choose Permanent or Temporary");
        }
        if (kind == AssignmentKind.TEMPORARY) {
            if (plannedEndDate == null || plannedEndDate.isBefore(today)) {
                throw new RuleViolationException("COVER_END_DATE_INVALID",
                    "Temporary cover end date must be today or later");
            }
        } else if (plannedEndDate != null) {
            throw new RuleViolationException("COVER_END_DATE_INVALID",
                "Permanent assignment must not have a planned end date");
        }
    }

    private static List<Long> validateBatchIds(List<Long> loanIds) {
        if (loanIds == null || loanIds.isEmpty()) {
            throw new RuleViolationException("BATCH_SIZE", "Select between 1 and " + MAX_BATCH_SIZE + " loans");
        }
        List<Long> distinct = loanIds.stream().distinct().toList();
        if (distinct.isEmpty() || distinct.size() > MAX_BATCH_SIZE) {
            throw new RuleViolationException("BATCH_SIZE", "Select between 1 and " + MAX_BATCH_SIZE + " loans");
        }
        return distinct;
    }

    private List<BusinessLoanAccount> lockAndCheckLoans(List<Long> ids, ScopeFilter scope) {
        List<BusinessLoanAccount> loans = loanRepository.lockAllByIdInOrderByIdAsc(ids);
        if (loans.size() != ids.size()) {
            Set<Long> found = new HashSet<>();
            for (BusinessLoanAccount loan : loans) {
                found.add(loan.getId());
            }
            Long missing = ids.stream().filter(id -> !found.contains(id)).findFirst().orElse(null);
            throw new NotFoundException("Loan not found: " + missing);
        }
        for (BusinessLoanAccount loan : loans) {
            scope.assertBranch(loan.getBranchId());
            if (!ASSIGNABLE_STATUSES.contains(loan.getStatus())) {
                throw new RuleViolationException("LOAN_NOT_ACTIVE",
                    "Loan " + loan.getLoanNumber() + " is " + loan.getStatus() + " and cannot be assigned");
            }
        }
        return loans;
    }

    private Map<Long, AgentLoanAssignment> mapOpenByLoan(List<Long> ids) {
        Map<Long, AgentLoanAssignment> map = new HashMap<>();
        for (AgentLoanAssignment row : assignmentRepository.findOpenByLoanIdIn(ids)) {
            map.put(row.getLoanId(), row);
        }
        return map;
    }

    private void requireEligible(Long agentUserId, Long branchId) {
        if (!agentEligibility.isEligible(agentUserId, branchId)) {
            throw new RuleViolationException("AGENT_NOT_ELIGIBLE",
                "Selected user is not an active field agent for this branch");
        }
    }

    private static Long resolveRevertTarget(AgentLoanAssignment current) {
        return current.getKind() == AssignmentKind.PERMANENT
            ? current.getAgentUserId()
            : current.getRevertToAgentUserId();
    }

    private void saveAllHandlingOpenConflict(List<AgentLoanAssignment> rows) {
        try {
            assignmentRepository.saveAllAndFlush(rows);
        } catch (DataIntegrityViolationException ex) {
            if (isDuplicateKey(ex)) {
                throw new ConflictException("CONCURRENT_CHANGE", "Assigned by someone else just now; refresh");
            }
            throw ex;
        }
    }

    private AgentLoanAssignment saveHandlingOpenConflict(AgentLoanAssignment row) {
        try {
            return assignmentRepository.saveAndFlush(row);
        } catch (DataIntegrityViolationException ex) {
            if (isDuplicateKey(ex)) {
                throw new ConflictException("CONCURRENT_CHANGE", "Assigned by someone else just now; refresh");
            }
            throw ex;
        }
    }

    private static boolean isDuplicateKey(DataIntegrityViolationException ex) {
        Throwable cur = ex;
        while (cur != null) {
            if (cur instanceof SQLException sqlEx && sqlEx.getErrorCode() == 1062) {
                return true;
            }
            String msg = cur.getMessage();
            if (msg != null && (msg.contains("uk_agent_loan_assignment_open") || msg.contains("Duplicate entry"))) {
                return true;
            }
            cur = cur.getCause();
        }
        return false;
    }

    private void recordAudit(
        String operation,
        AuditAction action,
        List<Long> loanIds,
        int processed,
        int notAssignedCount,
        String reason
    ) {
        Long rowId = loanIds.isEmpty() ? 0L : loanIds.getFirst();
        auditLogService.record(new AuditEvent(
            "sn_business",
            "agent_loan_assignment",
            rowId,
            action,
            null,
            Map.of(
                "operation", operation,
                "loanIds", loanIds,
                "processed", processed,
                "notAssignedCount", notAssignedCount
            ),
            trimReason(reason)
        ));
    }

    private AssignmentLoanRow toLoanRow(BusinessLoanAccount loan, AgentLoanAssignment open) {
        Set<Long> userIds = new HashSet<>();
        if (open != null) {
            userIds.add(open.getAgentUserId());
            if (open.getRevertToAgentUserId() != null) {
                userIds.add(open.getRevertToAgentUserId());
            }
        }
        Map<Long, String> names = staffReadService.displayNames(userIds);
        String branchName = branchReadService.nameOf(loan.getBranchId()).orElse("");
        String borrowerName = borrowerNamePort.nameOf(LoanType.BUSINESS, loan.getBorrowerId()).orElse("");
        return new AssignmentLoanRow(
            loan.getId(),
            loan.getLoanNumber(),
            borrowerName,
            loan.getBranchId(),
            branchName,
            loan.getStatus(),
            loan.getInstalmentAmount(),
            loan.getCachedOutstanding(),
            open == null ? null : open.getAgentUserId(),
            open == null ? null : names.get(open.getAgentUserId()),
            open == null ? null : open.getKind(),
            open == null ? null : open.getStartDate(),
            open == null ? null : open.getPlannedEndDate(),
            open == null ? null : open.getRevertToAgentUserId(),
            open == null || open.getRevertToAgentUserId() == null ? null : names.get(open.getRevertToAgentUserId())
        );
    }

    private static String trimReason(String reason) {
        if (reason == null) {
            return null;
        }
        String trimmed = reason.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
