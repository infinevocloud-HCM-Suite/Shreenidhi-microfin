package com.shreenidhi.microfin.business.agents;

import com.shreenidhi.microfin.business.agents.domain.AgentLoanAssignment;
import com.shreenidhi.microfin.business.agents.domain.AgentLoanAssignmentRepository;
import com.shreenidhi.microfin.business.agents.domain.AssignmentEndReason;
import com.shreenidhi.microfin.business.agents.domain.AssignmentKind;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccount;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccountRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Per-row transactional worker for {@link CoverEndJob} (rules 13–15). */
@Slf4j
@Component
@RequiredArgsConstructor
public class CoverEndWorker {

    private final AgentLoanAssignmentRepository assignmentRepository;
    private final BusinessLoanAccountRepository loanRepository;
    private final AgentEligibility agentEligibility;
    private final Clock clock;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean revertOne(Long assignmentId, LocalDate today) {
        Long loanId = assignmentRepository.findLoanIdById(assignmentId).orElse(null);
        if (loanId == null) {
            return false;
        }
        BusinessLoanAccount loan = loanRepository.lockById(loanId).orElse(null);
        if (loan == null) {
            return false;
        }

        AgentLoanAssignment row = assignmentRepository.lockById(assignmentId).orElse(null);
        if (row == null || !row.isOpen()
            || row.getKind() != AssignmentKind.TEMPORARY
            || row.getPlannedEndDate() == null
            || !row.getPlannedEndDate().isBefore(today)) {
            return false;
        }

        LocalDateTime now = AppTime.now(clock);
        if (!AgentAssignmentService.ASSIGNABLE_STATUSES.contains(loan.getStatus())) {
            if (loan.getStatus() == LoanStatus.CLOSED || loan.getStatus() == LoanStatus.FORECLOSED) {
                LocalDate closedOn = loan.getClosedOn() != null
                    ? loan.getClosedOn()
                    : loan.getStatusChangedAt().toLocalDate();
                row.close(closedOn, SystemUser.ID, now, AssignmentEndReason.LOAN_CLOSED);
                assignmentRepository.save(row);
                return true;
            }
            return false;
        }

        LocalDate plannedEnd = row.getPlannedEndDate();
        row.close(plannedEnd, SystemUser.ID, now, AssignmentEndReason.REVERTED);
        assignmentRepository.flush();

        Long revertTo = row.getRevertToAgentUserId();
        if (revertTo != null && agentEligibility.isEligible(revertTo, loan.getBranchId())) {
            AgentLoanAssignment reverted = new AgentLoanAssignment();
            reverted.setLoanId(loan.getId());
            reverted.setAgentUserId(revertTo);
            reverted.setKind(AssignmentKind.PERMANENT);
            reverted.setStartDate(plannedEnd.plusDays(1));
            reverted.setReason("Cover ended");
            assignmentRepository.save(reverted);
        } else {
            log.warn("agent-cover-end loan={} revertTo={} sent to pool", loan.getId(), revertTo);
        }
        return true;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean endClosed(Long assignmentId) {
        Long loanId = assignmentRepository.findLoanIdById(assignmentId).orElse(null);
        if (loanId == null) {
            return false;
        }
        BusinessLoanAccount loan = loanRepository.lockById(loanId).orElse(null);
        if (loan == null || (loan.getStatus() != LoanStatus.CLOSED && loan.getStatus() != LoanStatus.FORECLOSED)) {
            return false;
        }

        AgentLoanAssignment row = assignmentRepository.lockById(assignmentId).orElse(null);
        if (row == null || !row.isOpen()) {
            return false;
        }

        LocalDate closedOn = loan.getClosedOn() != null
            ? loan.getClosedOn()
            : loan.getStatusChangedAt().toLocalDate();
        row.close(closedOn, SystemUser.ID, AppTime.now(clock), AssignmentEndReason.LOAN_CLOSED);
        assignmentRepository.save(row);
        return true;
    }
}
