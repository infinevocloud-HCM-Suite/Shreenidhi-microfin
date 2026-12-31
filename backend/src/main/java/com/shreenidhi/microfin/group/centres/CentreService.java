package com.shreenidhi.microfin.group.centres;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ConflictException;
import com.shreenidhi.microfin.common.error.FieldValidationError;
import com.shreenidhi.microfin.common.error.FieldValidationException;
import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.common.security.CurrentUsers;
import com.shreenidhi.microfin.common.security.DataScopes;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.audit.AuditEvent;
import com.shreenidhi.microfin.core.audit.AuditLogService;
import com.shreenidhi.microfin.core.audit.domain.AuditAction;
import com.shreenidhi.microfin.core.identity.StaffReadService;
import com.shreenidhi.microfin.core.masters.BranchReadService;
import com.shreenidhi.microfin.core.numbers.NumberGenerator;
import com.shreenidhi.microfin.core.numbers.domain.NumberKind;
import com.shreenidhi.microfin.core.pipeline.ApplicationStatus;
import com.shreenidhi.microfin.core.settings.AppSettings;
import com.shreenidhi.microfin.group.applications.domain.GroupApplicationRepository;
import com.shreenidhi.microfin.group.centres.api.CentreAddMemberRequest;
import com.shreenidhi.microfin.group.centres.api.CentreAgentChangeRequest;
import com.shreenidhi.microfin.group.centres.api.CentreCreateRequest;
import com.shreenidhi.microfin.group.centres.api.CentreDetailResponse;
import com.shreenidhi.microfin.group.centres.api.CentreLeaderRequest;
import com.shreenidhi.microfin.group.centres.api.CentreRemoveMemberRequest;
import com.shreenidhi.microfin.group.centres.api.CentreSizeRequestCreate;
import com.shreenidhi.microfin.group.centres.api.CentreSizeRequestDecision;
import com.shreenidhi.microfin.group.centres.api.CentreSizeRequestRow;
import com.shreenidhi.microfin.group.centres.api.CentreStatusRequest;
import com.shreenidhi.microfin.group.centres.api.CentreUpdateRequest;
import com.shreenidhi.microfin.group.centres.domain.Centre;
import com.shreenidhi.microfin.group.centres.domain.CentreAgent;
import com.shreenidhi.microfin.group.centres.domain.CentreAgentRepository;
import com.shreenidhi.microfin.group.centres.domain.CentreMember;
import com.shreenidhi.microfin.group.centres.domain.CentreMemberRepository;
import com.shreenidhi.microfin.group.centres.domain.CentreRepository;
import com.shreenidhi.microfin.group.centres.domain.CentreSizeRequest;
import com.shreenidhi.microfin.group.centres.domain.CentreSizeRequestRepository;
import com.shreenidhi.microfin.group.centres.domain.CentreStatus;
import com.shreenidhi.microfin.group.centres.domain.SizeRequestStatus;
import com.shreenidhi.microfin.group.members.domain.Member;
import com.shreenidhi.microfin.group.members.domain.MemberRepository;
import com.shreenidhi.microfin.group.members.domain.MemberStatus;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanAccountRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Transactional write service for group centres, agent history, members, and size requests (T-42). */
@Service
@RequiredArgsConstructor
public class CentreService {

    private static final String SETTING_MIN_MEMBERS = "centre.default_min_members";
    private static final String SETTING_MAX_MEMBERS = "centre.default_max_members";
    private static final Set<LoanStatus> BLOCKING_LOAN_STATUSES = EnumSet.of(
        LoanStatus.ACTIVE, LoanStatus.OVERDUE, LoanStatus.NPA);
    private static final Set<ApplicationStatus> OPEN_APP_STATUSES = EnumSet.of(
        ApplicationStatus.IN_PROGRESS, ApplicationStatus.APPROVED);

    private final CentreRepository centreRepository;
    private final CentreAgentRepository centreAgentRepository;
    private final CentreMemberRepository centreMemberRepository;
    private final CentreSizeRequestRepository sizeRequestRepository;
    private final MemberRepository memberRepository;
    private final GroupLoanAccountRepository groupLoanAccountRepository;
    private final GroupApplicationRepository groupApplicationRepository;
    private final BranchReadService branchReadService;
    private final StaffReadService staffReadService;
    private final AppSettings appSettings;
    private final NumberGenerator numberGenerator;
    private final AuditLogService auditLogService;
    private final CentreQueryService queryService;
    private final Clock clock;

    @Transactional
    public CentreDetailResponse create(CentreCreateRequest req) {
        CurrentUsers.require();
        DataScopes.filter(CentrePermissions.CREATE).assertBranch(req.branchId());

        List<FieldValidationError> errors = new ArrayList<>();
        if (!branchReadService.activeBranchIds(List.of(RoleLoanType.GROUP, RoleLoanType.BOTH))
                .contains(req.branchId())) {
            errors.add(new FieldValidationError("branchId", "INACTIVE_BRANCH",
                "Branch is inactive or does not support group loans"));
        }

        if (!staffReadService.holdsPermissionInBranch(
                req.agentUserId(), LoanType.GROUP, CentrePermissions.HOLD, req.branchId())) {
            errors.add(new FieldValidationError("agentUserId", "AGENT_NOT_ELIGIBLE",
                "Selected agent is not active in this branch or cannot hold centres"));
        }

        int minMembers = req.minMembers() != null
            ? req.minMembers()
            : (int) appSettings.getLong(SETTING_MIN_MEMBERS);
        int maxMembers = req.maxMembers() != null
            ? req.maxMembers()
            : (int) appSettings.getLong(SETTING_MAX_MEMBERS);

        if (minMembers < 1 || maxMembers < minMembers) {
            errors.add(new FieldValidationError("maxMembers", "INVALID_CENTRE_SIZE",
                "Minimum members must be >= 1 and maximum >= minimum"));
        }
        if (!errors.isEmpty()) {
            throw new FieldValidationException(errors);
        }

        LocalDate today = AppTime.today(clock);
        Centre centre = new Centre();
        centre.setCentreNumber(numberGenerator.next(NumberKind.CENTRE, LoanType.GROUP, req.branchId(), today));
        centre.setName(req.name().trim());
        centre.setBranchId(req.branchId());
        centre.setMeetingDay(req.meetingDay());
        centre.setMeetingTime(req.meetingTime());
        centre.setMeetingPlace(trimToNull(req.meetingPlace()));
        centre.setMinMembers(minMembers);
        centre.setMaxMembers(maxMembers);
        centre.setStatus(CentreStatus.ACTIVE);
        Centre saved = centreRepository.saveAndFlush(centre);

        CentreAgent initialAgent = new CentreAgent();
        initialAgent.setCentreId(saved.getId());
        initialAgent.setAgentUserId(req.agentUserId());
        initialAgent.setStartDate(today);
        initialAgent.setReason("Initial centre assignment");
        centreAgentRepository.saveAndFlush(initialAgent);

        auditLogService.record(new AuditEvent(
            "sn_group", "centre", saved.getId(), AuditAction.INSERT,
            null, snapshot(saved, req.agentUserId()), "Centre created"));

        return queryService.buildDetail(saved);
    }

    @Transactional
    public CentreDetailResponse update(Long id, CentreUpdateRequest req) {
        CurrentUsers.require();
        Centre centre = lockCentre(id);
        DataScopes.filter(CentrePermissions.EDIT).assertBranch(centre.getBranchId());
        if (centre.getStatus() == CentreStatus.CLOSED) {
            throw new ConflictException("CENTRE_CLOSED", "Closed centres cannot be edited");
        }
        if (!Objects.equals(centre.getVersion(), req.version())) {
            throw new ConflictException("STALE_VERSION", "Centre was modified by another user; reload and retry");
        }

        int minMembers = req.minMembers() != null ? req.minMembers() : centre.getMinMembers();
        if (minMembers < 1 || minMembers > centre.getMaxMembers()) {
            throw new FieldValidationException(List.of(new FieldValidationError(
                "minMembers", "INVALID_CENTRE_SIZE", "Minimum members must be between 1 and maxMembers")));
        }

        Map<String, Object> before = snapshot(centre, null);
        centre.setName(req.name().trim());
        centre.setMeetingDay(req.meetingDay());
        centre.setMeetingTime(req.meetingTime());
        centre.setMeetingPlace(trimToNull(req.meetingPlace()));
        centre.setMinMembers(minMembers);
        Centre saved = centreRepository.saveAndFlush(centre);

        auditLogService.record(new AuditEvent(
            "sn_group", "centre", saved.getId(), AuditAction.UPDATE,
            before, snapshot(saved, null), "Centre updated"));

        return queryService.buildDetail(saved);
    }

    @Transactional
    public CentreDetailResponse changeStatus(Long id, CentreStatusRequest req) {
        CurrentUsers.require();
        Centre centre = lockCentre(id);
        DataScopes.filter(CentrePermissions.EDIT).assertBranch(centre.getBranchId());

        if (centre.getStatus() == CentreStatus.CLOSED) {
            throw new ConflictException("CENTRE_CLOSED", "Closed centres cannot change status");
        }
        if (centre.getStatus() == req.status()) {
            throw new RuleViolationException("STATUS_UNCHANGED", "Centre is already " + req.status());
        }
        if (req.status() == CentreStatus.CLOSED) {
            if (centreMemberRepository.existsByCentreIdAndLeftOnIsNull(id)) {
                throw new ConflictException("CENTRE_HAS_ACTIVE_MEMBERS",
                    "Remove all active members before closing the centre");
            }
            if (sizeRequestRepository.existsByCentreIdAndStatus(id, SizeRequestStatus.PENDING)) {
                throw new ConflictException("PENDING_SIZE_REQUEST_EXISTS",
                    "Decide the pending size request before closing the centre");
            }
        }

        Map<String, Object> before = Map.of("status", centre.getStatus().name());
        centre.setStatus(req.status());
        Centre saved = centreRepository.saveAndFlush(centre);

        auditLogService.record(new AuditEvent(
            "sn_group", "centre", saved.getId(), AuditAction.STATUS,
            before, Map.of("status", saved.getStatus().name()), trimToNull(req.reason())));

        return queryService.buildDetail(saved);
    }

    @Transactional
    public CentreDetailResponse changeAgent(Long id, CentreAgentChangeRequest req) {
        CurrentUsers.require();
        Centre centre = lockCentre(id);
        DataScopes.filter(CentrePermissions.EDIT).assertBranch(centre.getBranchId());

        if (centre.getStatus() == CentreStatus.CLOSED) {
            throw new ConflictException("CENTRE_CLOSED", "Cannot change agent on a closed centre");
        }
        CentreAgent current = centreAgentRepository.findByCentreIdAndEndDateIsNull(id).orElse(null);
        if (current != null && Objects.equals(current.getAgentUserId(), req.agentUserId())) {
            throw new RuleViolationException("AGENT_UNCHANGED", "Selected agent already holds this centre");
        }
        if (!staffReadService.holdsPermissionInBranch(
                req.agentUserId(), LoanType.GROUP, CentrePermissions.HOLD, centre.getBranchId())) {
            throw new FieldValidationException(List.of(new FieldValidationError(
                "agentUserId", "AGENT_NOT_ELIGIBLE",
                "Selected agent is not active in this branch or cannot hold centres")));
        }

        LocalDate today = AppTime.today(clock);
        Long previousAgentId = current != null ? current.getAgentUserId() : null;
        if (current != null) {
            current.setEndDate(today);
            centreAgentRepository.saveAndFlush(current);
        }

        CentreAgent next = new CentreAgent();
        next.setCentreId(id);
        next.setAgentUserId(req.agentUserId());
        next.setStartDate(today);
        next.setReason(req.reason().trim());
        try {
            centreAgentRepository.saveAndFlush(next);
        } catch (DataIntegrityViolationException ex) {
            if (isDuplicateKey(ex, "uk_centre_agent_open")) {
                throw new ConflictException("AGENT_CONFLICT", "Centre agent was changed concurrently; retry");
            }
            throw ex;
        }

        auditLogService.record(new AuditEvent(
            "sn_group", "centre", id, AuditAction.UPDATE,
            Map.of("agentUserId", String.valueOf(previousAgentId)),
            Map.of("agentUserId", String.valueOf(req.agentUserId())),
            req.reason().trim()));

        return queryService.buildDetail(centre);
    }

    @Transactional
    public CentreDetailResponse addMember(Long id, CentreAddMemberRequest req) {
        CurrentUsers.require();
        Centre centre = lockCentre(id);
        DataScopes.filter(CentrePermissions.MANAGE_MEMBERS).assertBranch(centre.getBranchId());

        if (centre.getStatus() != CentreStatus.ACTIVE) {
            throw new ConflictException("CENTRE_NOT_ACTIVE", "Members can only be added to an ACTIVE centre");
        }
        Member member = memberRepository.findById(req.memberId())
            .orElseThrow(() -> NotFoundException.withCode("MEMBER_NOT_FOUND", "Member not found"));

        if (!Objects.equals(member.getBranchId(), centre.getBranchId())) {
            throw new RuleViolationException("BRANCH_MISMATCH", "Member belongs to a different branch");
        }
        if (member.getStatus() != MemberStatus.ACTIVE) {
            throw new ConflictException("MEMBER_NOT_ACTIVE", "Only ACTIVE members can join a centre");
        }
        if (centreMemberRepository.findByMemberIdAndLeftOnIsNull(member.getId()).isPresent()) {
            throw new ConflictException("MEMBER_ALREADY_IN_CENTRE", "Member already belongs to an active centre");
        }
        long activeCount = centreMemberRepository.countByCentreIdAndLeftOnIsNull(id);
        if (activeCount >= centre.getMaxMembers()) {
            throw new ConflictException("CENTRE_FULL", "Centre has reached its maximum member capacity");
        }

        CentreMember cm = new CentreMember();
        cm.setCentreId(id);
        cm.setMemberId(member.getId());
        cm.setLeader(false);
        cm.setJoinedOn(AppTime.today(clock));
        try {
            centreMemberRepository.saveAndFlush(cm);
        } catch (DataIntegrityViolationException ex) {
            if (isDuplicateKey(ex, "uk_centre_member_active")) {
                throw new ConflictException("MEMBER_ALREADY_IN_CENTRE", "Member already belongs to an active centre");
            }
            throw ex;
        }

        return queryService.buildDetail(centre);
    }

    @Transactional
    public CentreDetailResponse removeMember(Long id, Long memberId, CentreRemoveMemberRequest req) {
        CurrentUsers.require();
        Centre centre = lockCentre(id);
        DataScopes.filter(CentrePermissions.MANAGE_MEMBERS).assertBranch(centre.getBranchId());

        CentreMember active = centreMemberRepository.findByCentreIdAndMemberIdAndLeftOnIsNull(id, memberId)
            .orElseThrow(() -> NotFoundException.withCode("MEMBER_NOT_IN_CENTRE", "Member is not active in this centre"));

        if (groupLoanAccountRepository.countByBorrowerIdAndStatusIn(memberId, BLOCKING_LOAN_STATUSES) > 0) {
            throw new ConflictException("MEMBER_HAS_ACTIVE_LOAN",
                "Member has an active, overdue, or NPA loan and cannot leave the centre");
        }
        if (groupApplicationRepository.existsByMemberIdAndStatusIn(memberId, OPEN_APP_STATUSES)) {
            throw new ConflictException("MEMBER_HAS_OPEN_APPLICATION",
                "Member has an open loan application and cannot leave the centre");
        }

        active.setLeftOn(AppTime.today(clock));
        active.setLeaveReason(req.reason().trim());
        active.setLeader(false);
        centreMemberRepository.saveAndFlush(active);

        return queryService.buildDetail(centre);
    }

    @Transactional
    public CentreDetailResponse setLeader(Long id, CentreLeaderRequest req) {
        CurrentUsers.require();
        Centre centre = lockCentre(id);
        DataScopes.filter(CentrePermissions.MANAGE_MEMBERS).assertBranch(centre.getBranchId());

        if (centre.getStatus() == CentreStatus.CLOSED) {
            throw new ConflictException("CENTRE_CLOSED", "Cannot change leader on a closed centre");
        }

        List<CentreMember> activeMembers = centreMemberRepository
            .findByCentreIdAndLeftOnIsNullOrderByLeaderDescJoinedOnAscIdAsc(id);

        CentreMember target = null;
        if (req.memberId() != null) {
            target = activeMembers.stream()
                .filter(cm -> Objects.equals(cm.getMemberId(), req.memberId()))
                .findFirst()
                .orElseThrow(() -> NotFoundException.withCode("MEMBER_NOT_IN_CENTRE",
                    "Member is not active in this centre"));
        }

        for (CentreMember cm : activeMembers) {
            if (cm.isLeader() && (target == null || !Objects.equals(cm.getId(), target.getId()))) {
                cm.setLeader(false);
                centreMemberRepository.saveAndFlush(cm);
            }
        }
        if (target != null && !target.isLeader()) {
            target.setLeader(true);
            centreMemberRepository.saveAndFlush(target);
        }

        return queryService.buildDetail(centre);
    }

    @Transactional
    public CentreSizeRequestRow requestSizeIncrease(Long id, CentreSizeRequestCreate req) {
        Long actorId = CurrentUsers.require().userId();
        Centre centre = lockCentre(id);
        DataScopes.filter(CentrePermissions.SIZE_REQUEST).assertBranch(centre.getBranchId());

        if (centre.getStatus() != CentreStatus.ACTIVE) {
            throw new ConflictException("CENTRE_NOT_ACTIVE", "Size requests require an ACTIVE centre");
        }
        if (req.requestedSize() <= centre.getMaxMembers()) {
            throw new FieldValidationException(List.of(new FieldValidationError(
                "requestedSize", "INVALID_REQUESTED_SIZE",
                "Requested size must be greater than current max members (" + centre.getMaxMembers() + ")")));
        }
        if (sizeRequestRepository.existsByCentreIdAndStatus(id, SizeRequestStatus.PENDING)) {
            throw new ConflictException("PENDING_SIZE_REQUEST_EXISTS",
                "A pending size request already exists for this centre");
        }

        CentreSizeRequest entity = new CentreSizeRequest();
        entity.setCentreId(id);
        entity.setCurrentSize(centre.getMaxMembers());
        entity.setRequestedSize(req.requestedSize());
        entity.setReason(req.reason().trim());
        entity.setStatus(SizeRequestStatus.PENDING);
        entity.setRequestedBy(actorId);
        entity.setRequestedAt(AppTime.now(clock));

        CentreSizeRequest saved;
        try {
            saved = sizeRequestRepository.saveAndFlush(entity);
        } catch (DataIntegrityViolationException ex) {
            if (isDuplicateKey(ex, "uk_centre_size_req_pending")) {
                throw new ConflictException("PENDING_SIZE_REQUEST_EXISTS",
                    "A pending size request already exists for this centre");
            }
            throw ex;
        }

        return mapSingleSizeRequest(saved, centre);
    }

    @Transactional
    public CentreSizeRequestRow approveSizeRequest(Long requestId, CentreSizeRequestDecision req) {
        Long actorId = CurrentUsers.require().userId();
        CentreSizeRequest lookup = sizeRequestRepository.findById(requestId)
            .orElseThrow(() -> NotFoundException.withCode("SIZE_REQUEST_NOT_FOUND", "Size request not found"));
        Centre centre = lockCentre(lookup.getCentreId());
        DataScopes.filter(CentrePermissions.SIZE_APPROVE).assertBranch(centre.getBranchId());
        CentreSizeRequest sizeReq = sizeRequestRepository.findByIdForUpdate(requestId)
            .orElseThrow(() -> NotFoundException.withCode("SIZE_REQUEST_NOT_FOUND", "Size request not found"));

        if (sizeReq.getStatus() != SizeRequestStatus.PENDING) {
            throw new ConflictException("SIZE_REQUEST_ALREADY_DECIDED", "Size request has already been decided");
        }

        int oldMax = centre.getMaxMembers();
        centre.setMaxMembers(sizeReq.getRequestedSize());
        centreRepository.saveAndFlush(centre);

        sizeReq.setStatus(SizeRequestStatus.APPROVED);
        sizeReq.setDecidedBy(actorId);
        sizeReq.setDecidedAt(AppTime.now(clock));
        sizeReq.setDecisionRemarks(req != null ? trimToNull(req.remarks()) : null);
        CentreSizeRequest saved = sizeRequestRepository.saveAndFlush(sizeReq);

        auditLogService.record(new AuditEvent(
            "sn_group", "centre", centre.getId(), AuditAction.UPDATE,
            Map.of("maxMembers", oldMax),
            Map.of("maxMembers", centre.getMaxMembers()),
            "Size request #" + requestId + " approved"));

        return mapSingleSizeRequest(saved, centre);
    }

    @Transactional
    public CentreSizeRequestRow rejectSizeRequest(Long requestId, CentreSizeRequestDecision req) {
        Long actorId = CurrentUsers.require().userId();
        CentreSizeRequest lookup = sizeRequestRepository.findById(requestId)
            .orElseThrow(() -> NotFoundException.withCode("SIZE_REQUEST_NOT_FOUND", "Size request not found"));
        Centre centre = lockCentre(lookup.getCentreId());
        DataScopes.filter(CentrePermissions.SIZE_APPROVE).assertBranch(centre.getBranchId());
        CentreSizeRequest sizeReq = sizeRequestRepository.findByIdForUpdate(requestId)
            .orElseThrow(() -> NotFoundException.withCode("SIZE_REQUEST_NOT_FOUND", "Size request not found"));

        if (sizeReq.getStatus() != SizeRequestStatus.PENDING) {
            throw new ConflictException("SIZE_REQUEST_ALREADY_DECIDED", "Size request has already been decided");
        }

        String remarks = req != null ? trimToNull(req.remarks()) : null;
        if (remarks == null || remarks.length() < 5) {
            throw new FieldValidationException(List.of(new FieldValidationError(
                "remarks", "REMARKS_REQUIRED", "Rejection remarks (5–500 characters) are required")));
        }

        sizeReq.setStatus(SizeRequestStatus.REJECTED);
        sizeReq.setDecidedBy(actorId);
        sizeReq.setDecidedAt(AppTime.now(clock));
        sizeReq.setDecisionRemarks(remarks);
        CentreSizeRequest saved = sizeRequestRepository.saveAndFlush(sizeReq);

        return mapSingleSizeRequest(saved, centre);
    }

    private Centre lockCentre(Long id) {
        return centreRepository.findByIdForUpdate(id)
            .orElseThrow(() -> NotFoundException.withCode("CENTRE_NOT_FOUND", "Centre not found"));
    }

    private CentreSizeRequestRow mapSingleSizeRequest(CentreSizeRequest saved, Centre centre) {
        String branchName = branchReadService.nameOf(centre.getBranchId()).orElse("");
        List<Long> userIds = saved.getDecidedBy() == null
            ? List.of(saved.getRequestedBy())
            : List.of(saved.getRequestedBy(), saved.getDecidedBy());
        Map<Long, String> userNames = staffReadService.displayNames(userIds);
        return queryService.toSizeRequestRow(saved, centre, branchName, userNames);
    }

    private static Map<String, Object> snapshot(Centre c, Long agentUserId) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("centreNumber", c.getCentreNumber());
        map.put("name", c.getName());
        map.put("branchId", c.getBranchId());
        map.put("meetingDay", c.getMeetingDay().name());
        map.put("minMembers", c.getMinMembers());
        map.put("maxMembers", c.getMaxMembers());
        map.put("status", c.getStatus().name());
        if (agentUserId != null) {
            map.put("agentUserId", agentUserId);
        }
        return map;
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static boolean isDuplicateKey(DataIntegrityViolationException ex, String constraintName) {
        Throwable cause = ex.getMostSpecificCause();
        String msg = cause != null ? cause.getMessage() : ex.getMessage();
        return msg != null && msg.contains(constraintName);
    }
}
