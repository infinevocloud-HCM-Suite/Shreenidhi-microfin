package com.shreenidhi.microfin.group.centres;

import static org.assertj.core.api.Assertions.assertThat;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.group.centres.GroupLoanOwnership.AgentSpan;
import com.shreenidhi.microfin.group.centres.GroupLoanOwnership.CentreSegment;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link GroupLoanOwnership} pure edge/boundary logic (T-53 U1). */
class GroupLoanOwnershipUnitTest {

    private final GroupLoanOwnership ownership = new GroupLoanOwnership(null, null);

    @Test // U1: null / empty inputs short-circuit without hitting DB
    void nullAndEmptyInputsReturnEmptySafely() {
        LocalDate d = LocalDate.of(2026, 12, 30);
        assertThat(ownership.loanType()).isEqualTo(LoanType.GROUP);
        assertThat(ownership.holds(null, 5L, d)).isFalse();
        assertThat(ownership.holds(1L, null, d)).isFalse();
        assertThat(ownership.holds(1L, 5L, null)).isFalse();
        assertThat(ownership.heldLoanIds(null, d)).isEmpty();
        assertThat(ownership.heldLoanIds(5L, null)).isEmpty();
        assertThat(ownership.holdersOf(null, d)).isEmpty();
        assertThat(ownership.holdersOf(List.of(), d)).isEmpty();
        assertThat(ownership.heldPeriods(null, d.minusDays(5), d)).isEmpty();
        assertThat(ownership.heldPeriods(5L, d, d.minusDays(1))).isEmpty();
        assertThat(ownership.holdersBetween(List.of(), d.minusDays(5), d)).isEmpty();
        assertThat(ownership.holdersBetween(List.of(1L), d, d.minusDays(1))).isEmpty();
    }

    @Test // U1: handoff boundary day prefers open (end_date IS NULL) assignment, then newest startDate/id
    void handoffDayPrefersOpenAssignmentThenNewestStart() {
        LocalDate start = LocalDate.of(2026, 12, 1);
        LocalDate handoff = LocalDate.of(2026, 12, 15);
        LocalDate end = LocalDate.of(2026, 12, 30);

        AgentSpan oldAgent = new AgentSpan(10L, 101L, start, handoff);
        AgentSpan newAgent = new AgentSpan(11L, 202L, handoff, null);

        // Before handoff: old agent
        assertThat(GroupLoanOwnership.pickWinnerOn(List.of(oldAgent, newAgent), handoff.minusDays(1)))
            .extracting(AgentSpan::agentUserId).isEqualTo(101L);
        // On handoff day: incoming open agent wins cleanly
        assertThat(GroupLoanOwnership.pickWinnerOn(List.of(oldAgent, newAgent), handoff))
            .extracting(AgentSpan::agentUserId).isEqualTo(202L);

        // Sweep across [Dec 1, Dec 30] partitions [Dec 1..Dec 14 -> 101] and [Dec 15..Dec 30 -> 202]
        List<CentreSegment> segs = GroupLoanOwnership.sweepCentreSegments(
            List.of(oldAgent, newAgent), start, end);
        assertThat(segs).containsExactly(
            new CentreSegment(101L, start, handoff.minusDays(1)),
            new CentreSegment(202L, handoff, end)
        );
    }

    @Test // U1: adjacent segments for same agent coalesce into a single continuous period
    void coalescesAdjacentSegmentsHeldBySameAgent() {
        LocalDate d1 = LocalDate.of(2026, 12, 1);
        LocalDate d2 = LocalDate.of(2026, 12, 10);
        LocalDate d3 = LocalDate.of(2026, 12, 20);

        AgentSpan first = new AgentSpan(1L, 55L, d1, d2);
        AgentSpan second = new AgentSpan(2L, 55L, d2.plusDays(1), d3);

        List<CentreSegment> segs = GroupLoanOwnership.sweepCentreSegments(List.of(first, second), d1, d3);
        assertThat(segs).containsExactly(new CentreSegment(55L, d1, d3));
    }
}
