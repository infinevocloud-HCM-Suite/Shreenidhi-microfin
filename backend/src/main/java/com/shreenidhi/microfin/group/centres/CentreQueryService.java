package com.shreenidhi.microfin.group.centres;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.common.security.CurrentUsers;
import com.shreenidhi.microfin.common.security.DataScopes;
import com.shreenidhi.microfin.common.security.ScopeFilter;
import com.shreenidhi.microfin.common.security.ScopeSpecifications;
import com.shreenidhi.microfin.core.identity.StaffReadService;
import com.shreenidhi.microfin.core.identity.StaffReadService.StaffRef;
import com.shreenidhi.microfin.core.masters.BranchReadService;
import com.shreenidhi.microfin.group.centres.api.CentreAgentHistoryRow;
import com.shreenidhi.microfin.group.centres.api.CentreDetailResponse;
import com.shreenidhi.microfin.group.centres.api.CentreListRow;
import com.shreenidhi.microfin.group.centres.api.CentreMemberRow;
import com.shreenidhi.microfin.group.centres.api.CentreSizeRequestRow;
import com.shreenidhi.microfin.group.centres.domain.Centre;
import com.shreenidhi.microfin.group.centres.domain.CentreAgent;
import com.shreenidhi.microfin.group.centres.domain.CentreAgentRepository;
import com.shreenidhi.microfin.group.centres.domain.CentreMember;
import com.shreenidhi.microfin.group.centres.domain.CentreMemberRepository;
import com.shreenidhi.microfin.group.centres.domain.CentreRepository;
import com.shreenidhi.microfin.group.centres.domain.CentreSizeRequest;
import com.shreenidhi.microfin.group.centres.domain.CentreSizeRequestRepository;
import com.shreenidhi.microfin.group.centres.domain.CentreStatus;
import com.shreenidhi.microfin.group.centres.domain.MeetingDay;
import com.shreenidhi.microfin.group.centres.domain.SizeRequestStatus;
import com.shreenidhi.microfin.group.members.domain.Member;
import com.shreenidhi.microfin.group.members.domain.MemberRepository;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Read-only query service for group centres, members, agent history, and size requests (T-42). */
@Service
@RequiredArgsConstructor
public class CentreQueryService {

    private static final int MAX_PAGE_SIZE = 100;

    private final CentreRepository centreRepository;
    private final CentreAgentRepository centreAgentRepository;
    private final CentreMemberRepository centreMemberRepository;
    private final CentreSizeRequestRepository sizeRequestRepository;
    private final MemberRepository memberRepository;
    private final BranchReadService branchReadService;
    private final StaffReadService staffReadService;

    @Transactional(readOnly = true)
    public Page<CentreListRow> list(
        String q,
        Long branchId,
        Set<CentreStatus> statuses,
        MeetingDay meetingDay,
        Long agentUserId,
        int page,
        int size,
        String sort
    ) {
        ScopeFilter scope = DataScopes.filter(CentrePermissions.VIEW);
        Specification<Centre> spec = ScopeSpecifications.of(scope, "branchId", CentreScope::own);

        if (q != null && !q.isBlank()) {
            String like = "%" + q.trim().toLowerCase() + "%";
            spec = spec.and((root, query, cb) -> cb.or(
                cb.like(cb.lower(root.get("name")), like),
                cb.like(cb.lower(root.get("centreNumber")), like)
            ));
        }
        if (branchId != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("branchId"), branchId));
        }
        if (statuses != null && !statuses.isEmpty()) {
            spec = spec.and((root, query, cb) -> root.get("status").in(statuses));
        }
        if (meetingDay != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("meetingDay"), meetingDay));
        }
        if (agentUserId != null) {
            spec = spec.and((root, query, cb) -> {
                var sub = query.subquery(Long.class);
                var ca = sub.from(CentreAgent.class);
                sub.select(ca.get("centreId")).where(
                    cb.equal(ca.get("centreId"), root.get("id")),
                    cb.isNull(ca.get("endDate")),
                    cb.equal(ca.get("agentUserId"), agentUserId)
                );
                return cb.exists(sub);
            });
        }

        Pageable pageable = PageRequest.of(
            Math.max(0, page),
            Math.clamp(size, 1, MAX_PAGE_SIZE),
            resolveSort(sort));
        Page<Centre> result = centreRepository.findAll(spec, pageable);
        List<Centre> rows = result.getContent();
        if (rows.isEmpty()) {
            return Page.empty(pageable);
        }

        List<Long> centreIds = rows.stream().map(Centre::getId).toList();
        Map<Long, String> branchNames = branchReadService.namesOf(
            rows.stream().map(Centre::getBranchId).collect(Collectors.toSet()));

        Map<Long, Integer> activeCounts = new HashMap<>();
        for (Object[] row : centreMemberRepository.countActiveByCentreIdIn(centreIds)) {
            activeCounts.put((Long) row[0], ((Number) row[1]).intValue());
        }

        Map<Long, CentreAgent> openAgents = centreAgentRepository.findByCentreIdInAndEndDateIsNull(centreIds).stream()
            .collect(Collectors.toMap(CentreAgent::getCentreId, a -> a, (a, b) -> a));
        Set<Long> agentIds = openAgents.values().stream()
            .map(CentreAgent::getAgentUserId)
            .collect(Collectors.toSet());
        Map<Long, String> agentNames = staffReadService.displayNames(agentIds);

        return result.map(c -> {
            CentreAgent open = openAgents.get(c.getId());
            Long openAgentId = open != null ? open.getAgentUserId() : null;
            return new CentreListRow(
                c.getId(),
                c.getCentreNumber(),
                c.getName(),
                c.getBranchId(),
                branchNames.getOrDefault(c.getBranchId(), ""),
                c.getMeetingDay(),
                c.getMeetingTime(),
                c.getMeetingPlace(),
                c.getMinMembers(),
                c.getMaxMembers(),
                activeCounts.getOrDefault(c.getId(), 0),
                openAgentId,
                openAgentId != null ? agentNames.getOrDefault(openAgentId, "") : null,
                c.getStatus(),
                c.getVersion()
            );
        });
    }

    @Transactional(readOnly = true)
    public CentreDetailResponse get(Long id) {
        ScopeFilter scope = DataScopes.filter(CentrePermissions.VIEW);
        Centre centre = centreRepository.findOne(
                ScopeSpecifications.<Centre>of(scope, "branchId", CentreScope::own)
                    .and((root, query, cb) -> cb.equal(root.get("id"), id)))
            .orElseThrow(() -> NotFoundException.withCode("CENTRE_NOT_FOUND", "Centre not found"));

        return buildDetail(centre);
    }

    @Transactional(readOnly = true)
    public CentreDetailResponse buildDetail(Centre centre) {
        String branchName = branchReadService.nameOf(centre.getBranchId()).orElse("");

        List<CentreMember> activeMembers = centreMemberRepository
            .findByCentreIdAndLeftOnIsNullOrderByLeaderDescJoinedOnAscIdAsc(centre.getId());
        Set<Long> memberIds = activeMembers.stream().map(CentreMember::getMemberId).collect(Collectors.toSet());
        Map<Long, Member> membersById = memberIds.isEmpty()
            ? Map.of()
            : memberRepository.findAllById(memberIds).stream()
                .collect(Collectors.toMap(Member::getId, m -> m));

        List<CentreMemberRow> memberRows = activeMembers.stream()
            .map(cm -> {
                Member m = membersById.get(cm.getMemberId());
                return new CentreMemberRow(
                    cm.getId(),
                    cm.getMemberId(),
                    m != null ? m.getMemberNumber() : "",
                    m != null ? m.displayName() : "",
                    m != null ? m.getPhone() : null,
                    m != null ? m.getStatus() : null,
                    cm.isLeader(),
                    cm.getJoinedOn()
                );
            })
            .toList();

        List<CentreAgent> agentHistory = centreAgentRepository.findByCentreIdOrderByStartDateDescIdDesc(centre.getId());
        List<CentreSizeRequest> sizeRequests = sizeRequestRepository
            .findByCentreIdOrderByRequestedAtDescIdDesc(centre.getId());

        Set<Long> userIds = new HashSet<>();
        agentHistory.forEach(a -> userIds.add(a.getAgentUserId()));
        sizeRequests.forEach(r -> {
            userIds.add(r.getRequestedBy());
            if (r.getDecidedBy() != null) {
                userIds.add(r.getDecidedBy());
            }
        });
        Map<Long, String> userNames = staffReadService.displayNames(userIds);

        CentreAgent currentAgent = agentHistory.stream()
            .filter(a -> a.getEndDate() == null)
            .findFirst()
            .orElse(null);

        List<CentreAgentHistoryRow> agentRows = agentHistory.stream()
            .map(a -> new CentreAgentHistoryRow(
                a.getId(),
                a.getAgentUserId(),
                userNames.getOrDefault(a.getAgentUserId(), ""),
                a.getStartDate(),
                a.getEndDate(),
                a.getReason()
            ))
            .toList();

        List<CentreSizeRequestRow> sizeRows = sizeRequests.stream()
            .map(r -> toSizeRequestRow(r, centre, branchName, userNames))
            .toList();

        return new CentreDetailResponse(
            centre.getId(),
            centre.getCentreNumber(),
            centre.getName(),
            centre.getBranchId(),
            branchName,
            centre.getMeetingDay(),
            centre.getMeetingTime(),
            centre.getMeetingPlace(),
            centre.getMinMembers(),
            centre.getMaxMembers(),
            activeMembers.size(),
            currentAgent != null ? currentAgent.getAgentUserId() : null,
            currentAgent != null ? userNames.getOrDefault(currentAgent.getAgentUserId(), "") : null,
            centre.getStatus(),
            centre.getVersion(),
            memberRows,
            agentRows,
            sizeRows
        );
    }

    @Transactional(readOnly = true)
    public List<StaffRef> eligibleAgents(Long branchId) {
        ScopeFilter scope = DataScopes.filter(CentrePermissions.VIEW);
        if (branchId != null) {
            scope.assertBranch(branchId);
            return staffReadService.activeHoldersInBranch(LoanType.GROUP, CentrePermissions.HOLD, branchId);
        }
        return List.of();
    }

    @Transactional(readOnly = true)
    public Page<CentreSizeRequestRow> listSizeRequests(
        boolean mineOnly,
        SizeRequestStatus status,
        Long branchId,
        Long centreId,
        int page,
        int size
    ) {
        ScopeFilter scope = CurrentUsers.require().hasAction(CentrePermissions.SIZE_APPROVE)
            ? DataScopes.filter(CentrePermissions.SIZE_APPROVE)
            : DataScopes.filter(CentrePermissions.VIEW);

        Specification<CentreSizeRequest> spec = (root, query, cb) -> {
            if (scope.isAll()) {
                return cb.conjunction();
            }
            var sub = query.subquery(Long.class);
            var c = sub.from(Centre.class);
            var branchPred = c.get("branchId").in(scope.branchParam());
            if (scope.isBranch()) {
                sub.select(c.get("id")).where(cb.equal(c.get("id"), root.get("centreId")), branchPred);
                return cb.exists(sub);
            }
            var caSub = query.subquery(Long.class);
            var ca = caSub.from(CentreAgent.class);
            caSub.select(ca.get("centreId")).where(
                cb.equal(ca.get("centreId"), c.get("id")),
                cb.isNull(ca.get("endDate")),
                cb.equal(ca.get("agentUserId"), scope.userId())
            );
            sub.select(c.get("id")).where(
                cb.equal(c.get("id"), root.get("centreId")),
                branchPred,
                cb.or(cb.equal(c.get("createdBy"), scope.userId()), cb.exists(caSub))
            );
            return cb.exists(sub);
        };

        if (mineOnly) {
            Long me = CurrentUsers.require().userId();
            spec = spec.and((root, query, cb) -> cb.equal(root.get("requestedBy"), me));
        }
        if (status != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("status"), status));
        }
        if (centreId != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("centreId"), centreId));
        }
        if (branchId != null) {
            spec = spec.and((root, query, cb) -> {
                var sub = query.subquery(Long.class);
                var c = sub.from(Centre.class);
                sub.select(c.get("id")).where(
                    cb.equal(c.get("id"), root.get("centreId")),
                    cb.equal(c.get("branchId"), branchId)
                );
                return cb.exists(sub);
            });
        }

        Pageable pageable = PageRequest.of(
            Math.max(0, page),
            Math.clamp(size, 1, MAX_PAGE_SIZE),
            Sort.by(Sort.Order.desc("requestedAt"), Sort.Order.desc("id")));
        Page<CentreSizeRequest> result = sizeRequestRepository.findAll(spec, pageable);
        List<CentreSizeRequest> rows = result.getContent();
        if (rows.isEmpty()) {
            return Page.empty(pageable);
        }

        Set<Long> centreIds = rows.stream().map(CentreSizeRequest::getCentreId).collect(Collectors.toSet());
        Map<Long, Centre> centresById = centreRepository.findAllById(centreIds).stream()
            .collect(Collectors.toMap(Centre::getId, c -> c));
        Map<Long, String> branchNames = branchReadService.namesOf(
            centresById.values().stream().map(Centre::getBranchId).collect(Collectors.toSet()));

        Set<Long> userIds = new HashSet<>();
        rows.forEach(r -> {
            userIds.add(r.getRequestedBy());
            if (r.getDecidedBy() != null) {
                userIds.add(r.getDecidedBy());
            }
        });
        Map<Long, String> userNames = staffReadService.displayNames(userIds);

        return result.map(r -> {
            Centre c = centresById.get(r.getCentreId());
            String bName = c != null ? branchNames.getOrDefault(c.getBranchId(), "") : "";
            return toSizeRequestRow(r, c, bName, userNames);
        });
    }

    CentreSizeRequestRow toSizeRequestRow(
        CentreSizeRequest r,
        Centre c,
        String branchName,
        Map<Long, String> userNames
    ) {
        return new CentreSizeRequestRow(
            r.getId(),
            r.getCentreId(),
            c != null ? c.getCentreNumber() : "",
            c != null ? c.getName() : "",
            c != null ? c.getBranchId() : null,
            branchName,
            r.getCurrentSize(),
            r.getRequestedSize(),
            r.getReason(),
            r.getStatus(),
            r.getRequestedBy(),
            userNames.getOrDefault(r.getRequestedBy(), ""),
            r.getRequestedAt(),
            r.getDecidedBy(),
            r.getDecidedBy() != null ? userNames.getOrDefault(r.getDecidedBy(), "") : null,
            r.getDecidedAt(),
            r.getDecisionRemarks()
        );
    }

    public static Set<CentreStatus> parseStatuses(Collection<String> raw) {
        if (raw == null || raw.isEmpty()) {
            return Set.of();
        }
        Set<CentreStatus> parsed = new HashSet<>();
        for (String item : raw) {
            if (item == null || item.isBlank()) {
                continue;
            }
            for (String token : item.split(",")) {
                String trimmed = token.trim();
                if (!trimmed.isEmpty()) {
                    try {
                        parsed.add(CentreStatus.valueOf(trimmed.toUpperCase(java.util.Locale.ROOT)));
                    } catch (IllegalArgumentException ex) {
                        throw new RuleViolationException("INVALID_FILTER", "Unsupported status filter");
                    }
                }
            }
        }
        return parsed;
    }

    private static Sort resolveSort(String sort) {
        if (sort == null || sort.isBlank()) {
            return Sort.by(Sort.Order.asc("name"), Sort.Order.asc("id"));
        }
        List<Sort.Order> orders = new ArrayList<>();
        String[] parts = sort.split(",");
        String field = parts[0].trim();
        Sort.Direction dir = parts.length > 1 && "desc".equalsIgnoreCase(parts[1].trim())
            ? Sort.Direction.DESC
            : Sort.Direction.ASC;
        switch (field) {
            case "centreNumber", "name", "meetingDay", "status", "maxMembers", "createdAt" ->
                orders.add(new Sort.Order(dir, field));
            default -> orders.add(new Sort.Order(Sort.Direction.ASC, "name"));
        }
        orders.add(new Sort.Order(Sort.Direction.ASC, "id"));
        return Sort.by(orders);
    }
}
