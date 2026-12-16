package com.shreenidhi.microfin.business.agents;

import com.shreenidhi.microfin.business.agents.domain.AgentLoanAssignmentRepository;
import com.shreenidhi.microfin.common.error.RuleViolation;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.identity.UserAccessChangeGuard;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Blocks removing a branch or deactivating a staff user who still holds business loans (rule 18, G-35). */
@Component
@RequiredArgsConstructor
public class BusinessAgentAccessGuard implements UserAccessChangeGuard {

    private final AgentLoanAssignmentRepository assignmentRepository;
    private final Clock clock;

    @Override
    @Transactional(readOnly = true)
    public List<RuleViolation> beforeBranchRemoved(Long userId, Long branchId) {
        LocalDate today = AppTime.today(clock);
        long count = assignmentRepository.countHeldInBranch(userId, branchId, today);
        return violationIfPositive("branchIds", count, "Holds " + count + " loans in this branch; move them first");
    }

    @Override
    @Transactional(readOnly = true)
    public List<RuleViolation> beforeDeactivate(Long userId) {
        LocalDate today = AppTime.today(clock);
        long count = assignmentRepository.countHeld(userId, today);
        return violationIfPositive("active", count, "Holds " + count + " loans; move them first");
    }

    private static List<RuleViolation> violationIfPositive(String field, long count, String message) {
        if (count <= 0) {
            return List.of();
        }
        return List.of(new RuleViolation(field, "AGENT_HOLDS_LOANS", message));
    }
}
