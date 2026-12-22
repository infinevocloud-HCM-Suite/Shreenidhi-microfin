package com.shreenidhi.microfin.business.agents;

import com.shreenidhi.microfin.business.agents.domain.AgentLoanAssignmentRepository;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.ledger.posting.LoanTypeOwnership;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** {@link LoanTypeOwnership} implementation for {@link LoanType#BUSINESS} backed by {@code agent_loan_assignment}. */
@Component
@RequiredArgsConstructor
public class BusinessLoanOwnership implements LoanTypeOwnership {

    private final AgentLoanAssignmentRepository assignmentRepository;

    @Override
    public LoanType loanType() {
        return LoanType.BUSINESS;
    }

    @Override
    @Transactional(readOnly = true)
    public boolean holds(Long loanId, Long userId, LocalDate on) {
        if (loanId == null || userId == null || on == null) {
            return false;
        }
        return assignmentRepository.existsCovering(loanId, userId, on);
    }

    @Override
    @Transactional(readOnly = true)
    public Set<Long> heldLoanIds(Long userId, LocalDate on) {
        if (userId == null || on == null) {
            return Set.of();
        }
        return new HashSet<>(assignmentRepository.findCoveringLoanIds(userId, on));
    }
}
