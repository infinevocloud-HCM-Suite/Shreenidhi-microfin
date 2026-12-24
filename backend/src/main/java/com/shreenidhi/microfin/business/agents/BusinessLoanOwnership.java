package com.shreenidhi.microfin.business.agents;

import com.shreenidhi.microfin.business.agents.domain.AgentLoanAssignment;
import com.shreenidhi.microfin.business.agents.domain.AgentLoanAssignmentRepository;
import com.shreenidhi.microfin.business.agents.domain.AssignmentKind;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.core.identity.StaffReadService;
import com.shreenidhi.microfin.ledger.posting.LoanOwnership;
import com.shreenidhi.microfin.ledger.posting.LoanTypeOwnership;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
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

    @Override
    @Transactional(readOnly = true)
    public List<LoanOwnership.HeldPeriod> heldPeriods(Long agentUserId, LocalDate from, LocalDate to) {
        if (agentUserId == null || from == null || to == null || from.isAfter(to)) {
            return List.of();
        }
        List<AgentLoanAssignment> rows = assignmentRepository.findOverlapping(agentUserId, from, to);
        if (rows.isEmpty()) {
            return List.of();
        }
        List<LoanOwnership.HeldPeriod> clipped = new ArrayList<>(rows.size());
        for (AgentLoanAssignment row : rows) {
            LocalDate effectiveStart = row.getStartDate().isAfter(from) ? row.getStartDate() : from;
            LocalDate effectiveEnd = to;
            if (row.getEndDate() != null && row.getEndDate().isBefore(effectiveEnd)) {
                effectiveEnd = row.getEndDate();
            }
            if (row.getPlannedEndDate() != null && row.getPlannedEndDate().isBefore(effectiveEnd)) {
                effectiveEnd = row.getPlannedEndDate();
            }
            if (!effectiveStart.isAfter(effectiveEnd)) {
                clipped.add(new LoanOwnership.HeldPeriod(row.getLoanId(), effectiveStart, effectiveEnd));
            }
        }
        if (clipped.isEmpty()) {
            return List.of();
        }
        clipped.sort(Comparator.comparing(LoanOwnership.HeldPeriod::loanId)
            .thenComparing(LoanOwnership.HeldPeriod::from)
            .thenComparing(LoanOwnership.HeldPeriod::to));

        List<LoanOwnership.HeldPeriod> merged = new ArrayList<>(clipped.size());
        for (LoanOwnership.HeldPeriod next : clipped) {
            if (merged.isEmpty()) {
                merged.add(next);
                continue;
            }
            LoanOwnership.HeldPeriod prev = merged.get(merged.size() - 1);
            if (prev.loanId().equals(next.loanId()) && !next.from().isAfter(prev.to().plusDays(1))) {
                LocalDate combinedTo = next.to().isAfter(prev.to()) ? next.to() : prev.to();
                merged.set(merged.size() - 1, new LoanOwnership.HeldPeriod(prev.loanId(), prev.from(), combinedTo));
            } else {
                merged.add(next);
            }
        }
        return List.copyOf(merged);
    }

    @Override
    @Transactional(readOnly = true)
    public List<LoanOwnership.AgentHeldPeriod> holdersBetween(
        Collection<Long> loanIds, LocalDate from, LocalDate to
    ) {
        if (loanIds == null || loanIds.isEmpty() || from == null || to == null || from.isAfter(to)) {
            return List.of();
        }
        List<Long> allIds = loanIds.stream().distinct().toList();
        List<AgentLoanAssignment> rawRows = new ArrayList<>();
        for (int start = 0; start < allIds.size(); start += 500) {
            List<Long> chunk = allIds.subList(start, Math.min(allIds.size(), start + 500));
            rawRows.addAll(assignmentRepository.findOverlappingByLoanIdIn(chunk, from, to));
        }
        if (rawRows.isEmpty()) {
            return List.of();
        }

        Map<Long, List<ClippedAssignment>> byLoan = new LinkedHashMap<>();
        Set<Long> agentIds = new HashSet<>();
        for (AgentLoanAssignment row : rawRows) {
            LocalDate s = row.getStartDate().isAfter(from) ? row.getStartDate() : from;
            LocalDate e = to;
            if (row.getEndDate() != null && row.getEndDate().isBefore(e)) {
                e = row.getEndDate();
            }
            if (row.getPlannedEndDate() != null && row.getPlannedEndDate().isBefore(e)) {
                e = row.getPlannedEndDate();
            }
            if (!s.isAfter(e)) {
                byLoan.computeIfAbsent(row.getLoanId(), k -> new ArrayList<>())
                    .add(new ClippedAssignment(row.getAgentUserId(), row.getKind() == AssignmentKind.TEMPORARY, s, e));
                agentIds.add(row.getAgentUserId());
            }
        }
        if (byLoan.isEmpty()) {
            return List.of();
        }

        Map<Long, String> names = staffReadService.displayNames(agentIds);
        List<LoanOwnership.AgentHeldPeriod> result = new ArrayList<>();
        for (Map.Entry<Long, List<ClippedAssignment>> entry : byLoan.entrySet()) {
            Long loanId = entry.getKey();
            List<ClippedAssignment> items = entry.getValue();
            TreeSet<LocalDate> boundaries = new TreeSet<>();
            for (ClippedAssignment item : items) {
                boundaries.add(item.start());
                boundaries.add(item.end().plusDays(1));
            }
            List<LocalDate> points = new ArrayList<>(boundaries);
            LoanOwnership.AgentHeldPeriod pending = null;
            for (int i = 0; i < points.size() - 1; i++) {
                LocalDate segStart = points.get(i);
                LocalDate segEnd = points.get(i + 1).minusDays(1);
                if (segStart.isAfter(segEnd)) {
                    continue;
                }
                ClippedAssignment winner = null;
                for (ClippedAssignment candidate : items) {
                    if (!candidate.start().isAfter(segStart) && !candidate.end().isBefore(segEnd)) {
                        winner = candidate; // items ordered cover-first, newest startDate, highest id
                        break;
                    }
                }
                if (winner == null) {
                    continue;
                }
                if (pending != null
                    && pending.agentUserId().equals(winner.agentUserId())
                    && pending.to().plusDays(1).equals(segStart)) {
                    pending = new LoanOwnership.AgentHeldPeriod(
                        loanId, pending.agentUserId(), pending.agentName(), pending.from(), segEnd);
                } else {
                    if (pending != null) {
                        result.add(pending);
                    }
                    pending = new LoanOwnership.AgentHeldPeriod(
                        loanId, winner.agentUserId(), names.get(winner.agentUserId()), segStart, segEnd);
                }
            }
            if (pending != null) {
                result.add(pending);
            }
        }
        return List.copyOf(result);
    }

    private record ClippedAssignment(Long agentUserId, boolean temporary, LocalDate start, LocalDate end) {
    }
}
