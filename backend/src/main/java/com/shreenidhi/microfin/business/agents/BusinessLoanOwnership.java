package com.shreenidhi.microfin.business.agents;

import com.shreenidhi.microfin.business.agents.domain.AgentLoanAssignment;
import com.shreenidhi.microfin.business.agents.domain.AgentLoanAssignmentRepository;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.core.identity.StaffReadService;
import com.shreenidhi.microfin.ledger.posting.LoanOwnership;
import com.shreenidhi.microfin.ledger.posting.LoanTypeOwnership;
import java.time.LocalDate;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** {@link LoanTypeOwnership} implementation for {@link LoanType#BUSINESS} backed by {@code agent_loan_assignment}. */
@Component
@RequiredArgsConstructor
public class BusinessLoanOwnership implements LoanTypeOwnership {

    private final AgentLoanAssignmentRepository assignmentRepository;
    private final StaffReadService staffReadService;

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

    @Override
    @Transactional(readOnly = true)
    public Map<Long, LoanOwnership.LoanHolder> holdersOf(Collection<Long> loanIds, LocalDate onDate) {
        if (loanIds == null || loanIds.isEmpty() || onDate == null) {
            return Map.of();
        }
        List<AgentLoanAssignment> rows = assignmentRepository.findCoveringByLoanIdIn(loanIds, onDate);
        if (rows.isEmpty()) {
            return Map.of();
        }
        Map<Long, Long> holderIdByLoan = new LinkedHashMap<>();
        Set<Long> agentIds = new HashSet<>();
        for (AgentLoanAssignment row : rows) {
            if (!holderIdByLoan.containsKey(row.getLoanId())) {
                holderIdByLoan.put(row.getLoanId(), row.getAgentUserId());
                agentIds.add(row.getAgentUserId());
            }
        }
        Map<Long, String> names = staffReadService.displayNames(agentIds);
        Map<Long, LoanOwnership.LoanHolder> result = new HashMap<>(holderIdByLoan.size());
        for (Map.Entry<Long, Long> entry : holderIdByLoan.entrySet()) {
            Long agentId = entry.getValue();
            result.put(entry.getKey(), new LoanOwnership.LoanHolder(agentId, names.get(agentId)));
        }
        return result;
    }
}
