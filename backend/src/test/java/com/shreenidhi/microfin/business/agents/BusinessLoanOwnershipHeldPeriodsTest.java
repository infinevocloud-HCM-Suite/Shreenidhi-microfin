package com.shreenidhi.microfin.business.agents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.shreenidhi.microfin.business.agents.domain.AgentLoanAssignment;
import com.shreenidhi.microfin.business.agents.domain.AgentLoanAssignmentRepository;
import com.shreenidhi.microfin.business.agents.domain.AssignmentEndReason;
import com.shreenidhi.microfin.business.agents.domain.AssignmentKind;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.core.identity.StaffReadService;
import com.shreenidhi.microfin.ledger.posting.CompositeLoanOwnership;
import com.shreenidhi.microfin.ledger.posting.LoanOwnership.HeldPeriod;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Unit tests (U4) for {@link BusinessLoanOwnership#heldPeriods} clipping, merging, and GROUP empty fallback. */
class BusinessLoanOwnershipHeldPeriodsTest {

    private static final LocalDate D = LocalDate.of(2026, 12, 22);

    @Test
    void clipsMergesAdjacentPeriodsAgreesWithHoldsAndReturnsEmptyForGroup() {
        AgentLoanAssignmentRepository repo = mock(AgentLoanAssignmentRepository.class);
        BusinessLoanOwnership bizOwnership = new BusinessLoanOwnership(repo, mock(StaffReadService.class));
        CompositeLoanOwnership composite = new CompositeLoanOwnership(List.of(bizOwnership));

        long agentId = 7L;
        long loanId = 55L;
        LocalDate from = D.minusDays(10);

        // PERMANENT [D-20, D-6], TEMPORARY [D-5, planned D-3] (unclosed by job), PERMANENT [D-1, open]
        AgentLoanAssignment perm1 = row(loanId, agentId, AssignmentKind.PERMANENT, D.minusDays(20), D.minusDays(6), null);
        AgentLoanAssignment temp = row(loanId, agentId, AssignmentKind.TEMPORARY, D.minusDays(5), null, D.minusDays(3));
        AgentLoanAssignment perm2 = row(loanId, agentId, AssignmentKind.PERMANENT, D.minusDays(1), null, null);
        List<AgentLoanAssignment> rows = List.of(perm1, temp, perm2);

        when(repo.findOverlapping(agentId, from, D)).thenReturn(rows);
        for (int offset = 0; offset <= 10; offset++) {
            LocalDate day = from.plusDays(offset);
            boolean expected = rows.stream().anyMatch(r ->
                !r.getStartDate().isAfter(day)
                    && (r.getEndDate() == null || !r.getEndDate().isBefore(day))
                    && (r.getPlannedEndDate() == null || !r.getPlannedEndDate().isBefore(day)));
            when(repo.existsCovering(loanId, agentId, day)).thenReturn(expected);
        }

        List<HeldPeriod> periods = composite.heldPeriods(LoanType.BUSINESS, agentId, from, D);
        assertThat(periods).containsExactly(
            new HeldPeriod(loanId, from, D.minusDays(3)),
            new HeldPeriod(loanId, D.minusDays(1), D));

        // Exact equivalence: day in periods iff holds(day) == true (D-2 is NOT held)
        for (int offset = 0; offset <= 10; offset++) {
            LocalDate day = from.plusDays(offset);
            boolean inPeriod = periods.stream()
                .anyMatch(p -> !day.isBefore(p.from()) && !day.isAfter(p.to()));
            assertThat(inPeriod)
                .as("date %s equivalence with holds()", day)
                .isEqualTo(composite.holds(LoanType.BUSINESS, loanId, agentId, day));
        }

        assertThat(composite.heldPeriods(LoanType.GROUP, agentId, from, D)).isEmpty();
    }

    private static AgentLoanAssignment row(
        Long loanId, Long agentId, AssignmentKind kind, LocalDate start, LocalDate end, LocalDate plannedEnd
    ) {
        AgentLoanAssignment a = new AgentLoanAssignment();
        a.setLoanId(loanId);
        a.setAgentUserId(agentId);
        a.setKind(kind);
        a.setStartDate(start);
        a.setPlannedEndDate(plannedEnd);
        if (end != null) {
            a.close(end, 1L, LocalDateTime.of(end, java.time.LocalTime.NOON), AssignmentEndReason.MOVED);
        }
        return a;
    }
}

