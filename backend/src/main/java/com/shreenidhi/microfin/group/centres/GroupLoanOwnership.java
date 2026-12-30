package com.shreenidhi.microfin.group.centres;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.core.identity.StaffReadService;
import com.shreenidhi.microfin.group.centres.domain.CentreAgent;
import com.shreenidhi.microfin.ledger.posting.LoanOwnership;
import com.shreenidhi.microfin.ledger.posting.LoanTypeOwnership;
import jakarta.persistence.EntityManager;
import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Group-loan implementation of {@link LoanTypeOwnership} backed by {@code sn_group.centre_agent} (H4, T-53).
 *
 * <p>Resolves a group loan's centre via {@code sn_group.loan_account.application_id} ->
 * {@code sn_group.member_loan_application.centre_id}. When two assignments share a boundary day
 * (handoff via {@code CentreService.changeAgent}), an open assignment ({@code end_date IS NULL}) takes
 * precedence, then newest {@code start_date}, then highest {@code id}.
 */
@Service
@RequiredArgsConstructor
public class GroupLoanOwnership implements LoanTypeOwnership {

    private static final int CHUNK_SIZE = 500;
    private static final Comparator<AgentSpan> WINNER_ORDER = Comparator
        .comparing((AgentSpan s) -> s.endDate() == null ? 0 : 1)
        .thenComparing(AgentSpan::startDate, Comparator.reverseOrder())
        .thenComparing(AgentSpan::id, Comparator.reverseOrder());

    private final EntityManager entityManager;
    private final StaffReadService staffReadService;

    @Override
    public LoanType loanType() {
        return LoanType.GROUP;
    }

    @Override
    @Transactional(readOnly = true)
    public boolean holds(Long loanId, Long userId, LocalDate on) {
        if (loanId == null || userId == null || on == null) {
            return false;
        }
        Map<Long, LoanOwnership.LoanHolder> holders = holdersOf(List.of(loanId), on);
        LoanOwnership.LoanHolder holder = holders.get(loanId);
        return holder != null && Objects.equals(holder.agentUserId(), userId);
    }

    @Override
    @Transactional(readOnly = true)
    public Set<Long> heldLoanIds(Long userId, LocalDate on) {
        if (userId == null || on == null) {
            return Set.of();
        }
        List<Long> candidateCentres = toLongList(entityManager.createNativeQuery("""
            SELECT DISTINCT ca.centre_id
              FROM sn_group.centre_agent ca
             WHERE ca.agent_user_id = :userId
               AND ca.start_date <= :onDate
               AND (ca.end_date IS NULL OR ca.end_date >= :onDate)
            """)
            .setParameter("userId", userId)
            .setParameter("onDate", on)
            .getResultList());
        if (candidateCentres.isEmpty()) {
            return Set.of();
        }

        Map<Long, List<AgentSpan>> spansByCentre = loadOverlappingByCentres(candidateCentres, on, on);
        Set<Long> winningCentres = new LinkedHashSet<>();
        for (Map.Entry<Long, List<AgentSpan>> entry : spansByCentre.entrySet()) {
            AgentSpan winner = pickWinnerOn(entry.getValue(), on);
            if (winner != null && Objects.equals(winner.agentUserId(), userId)) {
                winningCentres.add(entry.getKey());
            }
        }
        if (winningCentres.isEmpty()) {
            return Set.of();
        }

        Set<Long> loanIds = new LinkedHashSet<>();
        List<Long> centreList = List.copyOf(winningCentres);
        for (int start = 0; start < centreList.size(); start += CHUNK_SIZE) {
            List<Long> chunk = centreList.subList(start, Math.min(centreList.size(), start + CHUNK_SIZE));
            @SuppressWarnings("unchecked")
            List<Number> rows = entityManager.createNativeQuery("""
                SELECT la.id
                  FROM sn_group.loan_account la
                  JOIN sn_group.member_loan_application app ON app.id = la.application_id
                 WHERE app.centre_id IN :centreIds
                """)
                .setParameter("centreIds", chunk)
                .getResultList();
            for (Number row : rows) {
                loanIds.add(row.longValue());
            }
        }
        return Set.copyOf(loanIds);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, LoanOwnership.LoanHolder> holdersOf(Collection<Long> loanIds, LocalDate onDate) {
        if (loanIds == null || loanIds.isEmpty() || onDate == null) {
            return Map.of();
        }
        Map<Long, Long> centreByLoan = loadCentreIdsByLoan(loanIds);
        if (centreByLoan.isEmpty()) {
            return Map.of();
        }
        Set<Long> centreIds = new LinkedHashSet<>(centreByLoan.values());
        Map<Long, List<AgentSpan>> spansByCentre = loadOverlappingByCentres(centreIds, onDate, onDate);

        Map<Long, Long> winnerAgentByCentre = new HashMap<>();
        Set<Long> agentIds = new HashSet<>();
        for (Map.Entry<Long, List<AgentSpan>> entry : spansByCentre.entrySet()) {
            AgentSpan winner = pickWinnerOn(entry.getValue(), onDate);
            if (winner != null) {
                winnerAgentByCentre.put(entry.getKey(), winner.agentUserId());
                agentIds.add(winner.agentUserId());
            }
        }
        if (winnerAgentByCentre.isEmpty()) {
            return Map.of();
        }

        Map<Long, String> names = staffReadService.displayNames(agentIds);
        Map<Long, LoanOwnership.LoanHolder> result = new LinkedHashMap<>();
        for (Map.Entry<Long, Long> entry : centreByLoan.entrySet()) {
            Long agentId = winnerAgentByCentre.get(entry.getValue());
            if (agentId != null) {
                result.put(entry.getKey(), new LoanOwnership.LoanHolder(agentId, names.get(agentId)));
            }
        }
        return Map.copyOf(result);
    }

    @Override
    @Transactional(readOnly = true)
    public List<LoanOwnership.HeldPeriod> heldPeriods(Long agentUserId, LocalDate from, LocalDate to) {
        if (agentUserId == null || from == null || to == null || from.isAfter(to)) {
            return List.of();
        }
        List<Long> candidateCentres = toLongList(entityManager.createNativeQuery("""
            SELECT DISTINCT ca.centre_id
              FROM sn_group.centre_agent ca
             WHERE ca.agent_user_id = :userId
               AND ca.start_date <= :toDate
               AND (ca.end_date IS NULL OR ca.end_date >= :fromDate)
            """)
            .setParameter("userId", agentUserId)
            .setParameter("fromDate", from)
            .setParameter("toDate", to)
            .getResultList());
        if (candidateCentres.isEmpty()) {
            return List.of();
        }

        Map<Long, List<CentreSegment>> segmentsByCentre = resolveCentreSegments(candidateCentres, from, to);
        Map<Long, List<CentreSegment>> heldSegmentsByCentre = new LinkedHashMap<>();
        for (Map.Entry<Long, List<CentreSegment>> entry : segmentsByCentre.entrySet()) {
            List<CentreSegment> mine = entry.getValue().stream()
                .filter(seg -> Objects.equals(seg.agentUserId(), agentUserId))
                .toList();
            if (!mine.isEmpty()) {
                heldSegmentsByCentre.put(entry.getKey(), mine);
            }
        }
        if (heldSegmentsByCentre.isEmpty()) {
            return List.of();
        }

        Map<Long, List<Long>> loansByCentre = loadLoanIdsByCentre(heldSegmentsByCentre.keySet());
        List<LoanOwnership.HeldPeriod> result = new ArrayList<>();
        for (Map.Entry<Long, List<Long>> entry : loansByCentre.entrySet()) {
            List<CentreSegment> segs = heldSegmentsByCentre.getOrDefault(entry.getKey(), List.of());
            for (Long loanId : entry.getValue()) {
                for (CentreSegment seg : segs) {
                    result.add(new LoanOwnership.HeldPeriod(loanId, seg.from(), seg.to()));
                }
            }
        }
        result.sort(Comparator.comparing(LoanOwnership.HeldPeriod::loanId)
            .thenComparing(LoanOwnership.HeldPeriod::from));
        return List.copyOf(result);
    }

    @Override
    @Transactional(readOnly = true)
    public List<LoanOwnership.AgentHeldPeriod> holdersBetween(
        Collection<Long> loanIds,
        LocalDate from,
        LocalDate to
    ) {
        if (loanIds == null || loanIds.isEmpty() || from == null || to == null || from.isAfter(to)) {
            return List.of();
        }
        Map<Long, Long> centreByLoan = loadCentreIdsByLoan(loanIds);
        if (centreByLoan.isEmpty()) {
            return List.of();
        }
        Set<Long> centreIds = new LinkedHashSet<>(centreByLoan.values());
        Map<Long, List<CentreSegment>> segmentsByCentre = resolveCentreSegments(centreIds, from, to);
        if (segmentsByCentre.isEmpty()) {
            return List.of();
        }

        Set<Long> agentIds = new HashSet<>();
        segmentsByCentre.values().forEach(list -> list.forEach(s -> agentIds.add(s.agentUserId())));
        Map<Long, String> names = staffReadService.displayNames(agentIds);

        List<LoanOwnership.AgentHeldPeriod> result = new ArrayList<>();
        for (Map.Entry<Long, Long> entry : centreByLoan.entrySet()) {
            Long loanId = entry.getKey();
            List<CentreSegment> segs = segmentsByCentre.getOrDefault(entry.getValue(), List.of());
            for (CentreSegment seg : segs) {
                result.add(new LoanOwnership.AgentHeldPeriod(
                    loanId, seg.agentUserId(), names.get(seg.agentUserId()), seg.from(), seg.to()));
            }
        }
        return List.copyOf(result);
    }

    static AgentSpan pickWinnerOn(List<AgentSpan> spans, LocalDate date) {
        if (spans == null || spans.isEmpty() || date == null) {
            return null;
        }
        return spans.stream()
            .filter(s -> !s.startDate().isAfter(date) && (s.endDate() == null || !s.endDate().isBefore(date)))
            .min(WINNER_ORDER)
            .orElse(null);
    }

    static List<CentreSegment> sweepCentreSegments(List<AgentSpan> spans, LocalDate from, LocalDate to) {
        if (spans == null || spans.isEmpty() || from.isAfter(to)) {
            return List.of();
        }
        List<AgentSpan> sorted = spans.stream().sorted(WINNER_ORDER).toList();
        TreeSet<LocalDate> boundaries = new TreeSet<>();
        for (AgentSpan s : sorted) {
            LocalDate clippedStart = s.startDate().isAfter(from) ? s.startDate() : from;
            LocalDate clippedEnd = (s.endDate() != null && s.endDate().isBefore(to)) ? s.endDate() : to;
            if (!clippedStart.isAfter(clippedEnd)) {
                boundaries.add(clippedStart);
                boundaries.add(clippedEnd.plusDays(1));
            }
        }
        if (boundaries.size() < 2) {
            return List.of();
        }

        List<LocalDate> points = new ArrayList<>(boundaries);
        List<CentreSegment> merged = new ArrayList<>();
        CentreSegment pending = null;
        for (int i = 0; i < points.size() - 1; i++) {
            LocalDate segStart = points.get(i);
            LocalDate segEnd = points.get(i + 1).minusDays(1);
            if (segStart.isAfter(segEnd)) {
                continue;
            }
            AgentSpan winner = null;
            for (AgentSpan candidate : sorted) {
                if (!candidate.startDate().isAfter(segStart)
                    && (candidate.endDate() == null || !candidate.endDate().isBefore(segEnd))) {
                    winner = candidate;
                    break;
                }
            }
            if (winner == null) {
                continue;
            }
            if (pending != null
                && Objects.equals(pending.agentUserId(), winner.agentUserId())
                && pending.to().plusDays(1).equals(segStart)) {
                pending = new CentreSegment(pending.agentUserId(), pending.from(), segEnd);
            } else {
                if (pending != null) {
                    merged.add(pending);
                }
                pending = new CentreSegment(winner.agentUserId(), segStart, segEnd);
            }
        }
        if (pending != null) {
            merged.add(pending);
        }
        return List.copyOf(merged);
    }

    private Map<Long, List<CentreSegment>> resolveCentreSegments(
        Collection<Long> centreIds, LocalDate from, LocalDate to
    ) {
        Map<Long, List<AgentSpan>> spansByCentre = loadOverlappingByCentres(centreIds, from, to);
        if (spansByCentre.isEmpty()) {
            return Map.of();
        }
        Map<Long, List<CentreSegment>> out = new LinkedHashMap<>();
        for (Map.Entry<Long, List<AgentSpan>> entry : spansByCentre.entrySet()) {
            List<CentreSegment> segs = sweepCentreSegments(entry.getValue(), from, to);
            if (!segs.isEmpty()) {
                out.put(entry.getKey(), segs);
            }
        }
        return out;
    }

    private Map<Long, Long> loadCentreIdsByLoan(Collection<Long> loanIds) {
        List<Long> distinct = loanIds.stream().filter(Objects::nonNull).distinct().toList();
        Map<Long, Long> out = new LinkedHashMap<>();
        for (int start = 0; start < distinct.size(); start += CHUNK_SIZE) {
            List<Long> chunk = distinct.subList(start, Math.min(distinct.size(), start + CHUNK_SIZE));
            @SuppressWarnings("unchecked")
            List<Object[]> rows = entityManager.createNativeQuery("""
                SELECT la.id, app.centre_id
                  FROM sn_group.loan_account la
                  JOIN sn_group.member_loan_application app ON app.id = la.application_id
                 WHERE la.id IN :loanIds
                """)
                .setParameter("loanIds", chunk)
                .getResultList();
            for (Object[] row : rows) {
                out.put(((Number) row[0]).longValue(), ((Number) row[1]).longValue());
            }
        }
        return out;
    }

    private Map<Long, List<Long>> loadLoanIdsByCentre(Collection<Long> centreIds) {
        List<Long> distinct = centreIds.stream().filter(Objects::nonNull).distinct().toList();
        Map<Long, List<Long>> out = new LinkedHashMap<>();
        for (int start = 0; start < distinct.size(); start += CHUNK_SIZE) {
            List<Long> chunk = distinct.subList(start, Math.min(distinct.size(), start + CHUNK_SIZE));
            @SuppressWarnings("unchecked")
            List<Object[]> rows = entityManager.createNativeQuery("""
                SELECT app.centre_id, la.id
                  FROM sn_group.loan_account la
                  JOIN sn_group.member_loan_application app ON app.id = la.application_id
                 WHERE app.centre_id IN :centreIds
                 ORDER BY la.id ASC
                """)
                .setParameter("centreIds", chunk)
                .getResultList();
            for (Object[] row : rows) {
                out.computeIfAbsent(((Number) row[0]).longValue(), ignored -> new ArrayList<>())
                    .add(((Number) row[1]).longValue());
            }
        }
        return out;
    }

    private Map<Long, List<AgentSpan>> loadOverlappingByCentres(
        Collection<Long> centreIds, LocalDate from, LocalDate to
    ) {
        List<Long> distinct = centreIds.stream().filter(Objects::nonNull).distinct().toList();
        Map<Long, List<AgentSpan>> out = new LinkedHashMap<>();
        for (int start = 0; start < distinct.size(); start += CHUNK_SIZE) {
            List<Long> chunk = distinct.subList(start, Math.min(distinct.size(), start + CHUNK_SIZE));
            @SuppressWarnings("unchecked")
            List<Object[]> rows = entityManager.createNativeQuery("""
                SELECT ca.id, ca.centre_id, ca.agent_user_id, ca.start_date, ca.end_date
                  FROM sn_group.centre_agent ca
                 WHERE ca.centre_id IN :centreIds
                   AND ca.start_date <= :toDate
                   AND (ca.end_date IS NULL OR ca.end_date >= :fromDate)
                """)
                .setParameter("centreIds", chunk)
                .setParameter("fromDate", from)
                .setParameter("toDate", to)
                .getResultList();
            for (Object[] row : rows) {
                long id = ((Number) row[0]).longValue();
                long centreId = ((Number) row[1]).longValue();
                long agentId = ((Number) row[2]).longValue();
                LocalDate sDate = toLocalDate(row[3]);
                LocalDate eDate = toLocalDate(row[4]);
                out.computeIfAbsent(centreId, ignored -> new ArrayList<>())
                    .add(new AgentSpan(id, agentId, sDate, eDate));
            }
        }
        return out;
    }

    private static List<Long> toLongList(List<?> rows) {
        List<Long> out = new ArrayList<>(rows.size());
        for (Object r : rows) {
            out.add(((Number) r).longValue());
        }
        return out;
    }

    private static LocalDate toLocalDate(Object val) {
        if (val == null) {
            return null;
        }
        if (val instanceof LocalDate ld) {
            return ld;
        }
        if (val instanceof Date d) {
            return d.toLocalDate();
        }
        if (val instanceof java.sql.Timestamp ts) {
            return ts.toLocalDateTime().toLocalDate();
        }
        return LocalDate.parse(val.toString());
    }

    record AgentSpan(long id, long agentUserId, LocalDate startDate, LocalDate endDate) {
    }

    record CentreSegment(long agentUserId, LocalDate from, LocalDate to) {
    }
}
