package com.shreenidhi.microfin.core.pipeline;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ConflictException;
import com.shreenidhi.microfin.common.error.ForbiddenException;
import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.CurrentUsers;
import com.shreenidhi.microfin.common.security.DataScopes;
import com.shreenidhi.microfin.common.security.ScopeFilter;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.common.web.RequestIdFilter;
import com.shreenidhi.microfin.core.identity.domain.User;
import com.shreenidhi.microfin.core.identity.domain.UserRepository;
import com.shreenidhi.microfin.core.pipeline.api.StageEventView;
import com.shreenidhi.microfin.core.pipeline.api.StageInfo;
import com.shreenidhi.microfin.core.pipeline.api.StageView;
import com.shreenidhi.microfin.core.pipeline.domain.Stage;
import com.shreenidhi.microfin.core.pipeline.domain.StageEvent;
import com.shreenidhi.microfin.core.pipeline.domain.StageEventRepository;
import java.time.Clock;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.MDC;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Sole authority for moving loan applications across pipeline stages, enforcing stage permissions, scope,
 * send-back barriers, optimistic stage checks, insert-only history, and audit events.
 */
@Service
public class StageEngine {

    private static final int MAX_REMARKS_LENGTH = 500;

    private final StageList stageList;
    private final StageEventRepository stageEventRepository;
    private final UserRepository userRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock clock;
    private final Map<LoanType, StageSubjectPort> ports = new EnumMap<>(LoanType.class);

    public StageEngine(
        StageList stageList,
        StageEventRepository stageEventRepository,
        UserRepository userRepository,
        ApplicationEventPublisher eventPublisher,
        Clock clock,
        List<StageSubjectPort> portBeans
    ) {
        this.stageList = stageList;
        this.stageEventRepository = stageEventRepository;
        this.userRepository = userRepository;
        this.eventPublisher = eventPublisher;
        this.clock = clock;
        for (StageSubjectPort port : portBeans) {
            StageSubjectPort prev = this.ports.put(port.loanType(), port);
            if (prev != null) {
                throw new IllegalStateException("Duplicate StageSubjectPort for loanType " + port.loanType());
            }
        }
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public StageView start(StageRef ref) {
        Objects.requireNonNull(ref, "ref must not be null");
        CurrentUser user = CurrentUsers.require();
        StageSubjectPort port = requirePort(ref.loanType(), ref.applicationId());
        StageState state = lockActiveApplication(port, ref.applicationId());

        Stage applyStage = stageList.get(ref.loanType(), StageList.FIRST_STAGE);
        assertActionAndScope(port, ref.applicationId(), user, applyStage.getPermissionCode(), state);

        if (state.currentStage() != null) {
            throw new ConflictException("Application has already started stage flow");
        }
        StageInfo nextStage = stageList.next(ref.loanType(), StageList.FIRST_STAGE)
            .orElseThrow(() -> new IllegalStateException("No stage configured after APPLY for " + ref.loanType()));

        StageChange change = new StageChange(
            nextStage.code(), StageStatus.PENDING, ApplicationStatus.IN_PROGRESS, null);
        return applyAndRecord(
            port, ref, user, StageEventKind.START,
            StageList.FIRST_STAGE, null, state.status(), change, null);
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public StageView complete(StageRef ref, String stageCode, String remarks) {
        Objects.requireNonNull(ref, "ref must not be null");
        CurrentUser user = CurrentUsers.require();
        StageSubjectPort port = requirePort(ref.loanType(), ref.applicationId());
        StageState state = lockActiveApplication(port, ref.applicationId());

        if (state.currentStage() == null) {
            throw new ConflictException("Application has not started stage flow");
        }
        Stage current = authorizeStageCommand(port, ref.applicationId(), user, ref.loanType(), state, stageCode);
        if (state.stageStatus() != StageStatus.PENDING && state.stageStatus() != StageStatus.SENT_BACK) {
            throw new ConflictException("Stage cannot be completed from status " + state.stageStatus());
        }

        String cleanedRemarks = normalizeOptionalRemarks(remarks);
        var nextOpt = stageList.next(ref.loanType(), current.getCode());
        StageChange change;
        if (nextOpt.isPresent()) {
            StageInfo next = nextOpt.get();
            ApplicationStatus nextStatus = stageList.isLast(ref.loanType(), next.code())
                ? ApplicationStatus.APPROVED
                : ApplicationStatus.IN_PROGRESS;
            change = new StageChange(next.code(), StageStatus.PENDING, nextStatus, null);
        } else {
            change = new StageChange(current.getCode(), StageStatus.DONE, ApplicationStatus.DISBURSED, null);
        }

        return applyAndRecord(
            port, ref, user, StageEventKind.COMPLETE,
            current.getCode(), state.stageStatus(), state.status(), change, cleanedRemarks);
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public StageView sendBack(StageRef ref, String expectedStage, String toStage, String reason) {
        return sendBack(ref, expectedStage, toStage, reason, CommandOrigin.STAGE_SERVICE);
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public StageView sendBack(
        StageRef ref,
        String expectedStage,
        String toStage,
        String reason,
        CommandOrigin origin
    ) {
        Objects.requireNonNull(ref, "ref must not be null");
        Objects.requireNonNull(origin, "origin must not be null");
        CurrentUser user = CurrentUsers.require();
        StageSubjectPort port = requirePort(ref.loanType(), ref.applicationId());
        StageState state = lockActiveApplication(port, ref.applicationId());

        if (state.currentStage() == null) {
            throw new ConflictException("Application has not started stage flow");
        }
        Stage current = authorizeStageCommand(port, ref.applicationId(), user, ref.loanType(), state, expectedStage);
        assertGenericCommandAllowed(port, current, origin, StageEventKind.SEND_BACK);

        String cleanedReason = normalizeRequiredReason(reason);
        Stage target = stageList.getActive(ref.loanType(), toStage);
        if (target.getSortOrder() >= current.getSortOrder()) {
            throw new RuleViolationException(
                "STAGE_NOT_EARLIER",
                "Target stage " + toStage + " is not earlier than " + current.getCode());
        }

        for (Stage candidate : stageList.allStages(ref.loanType())) {
            if (candidate.isSendBackBarrier()
                && candidate.getSortOrder() < current.getSortOrder()
                && target.getSortOrder() < candidate.getSortOrder()) {
                throw new RuleViolationException(
                    "SEND_BACK_PAST_BARRIER",
                    "Cannot send back past barrier stage " + candidate.getCode());
            }
        }

        StageChange change = new StageChange(
            target.getCode(), StageStatus.SENT_BACK, ApplicationStatus.IN_PROGRESS, null);
        return applyAndRecord(
            port, ref, user, StageEventKind.SEND_BACK,
            current.getCode(), state.stageStatus(), state.status(), change, cleanedReason);
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public StageView reject(StageRef ref, String expectedStage, String reason) {
        return reject(ref, expectedStage, reason, CommandOrigin.STAGE_SERVICE);
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public StageView reject(
        StageRef ref,
        String expectedStage,
        String reason,
        CommandOrigin origin
    ) {
        Objects.requireNonNull(ref, "ref must not be null");
        Objects.requireNonNull(origin, "origin must not be null");
        CurrentUser user = CurrentUsers.require();
        StageSubjectPort port = requirePort(ref.loanType(), ref.applicationId());
        StageState state = lockActiveApplication(port, ref.applicationId());

        if (state.currentStage() == null) {
            throw new ConflictException("Application has not started stage flow");
        }
        Stage current = authorizeStageCommand(port, ref.applicationId(), user, ref.loanType(), state, expectedStage);
        assertGenericCommandAllowed(port, current, origin, StageEventKind.REJECT);

        String cleanedReason = normalizeRequiredReason(reason);
        StageChange change = new StageChange(
            current.getCode(), StageStatus.FAILED, ApplicationStatus.REJECTED, cleanedReason);
        return applyAndRecord(
            port, ref, user, StageEventKind.REJECT,
            current.getCode(), state.stageStatus(), state.status(), change, cleanedReason);
    }

    @Transactional(readOnly = true)
    public List<StageInfo> stages() {
        CurrentUser user = CurrentUsers.require();
        return stageList.active(user.loanType());
    }

    @Transactional(readOnly = true)
    public List<StageEventView> history(Long applicationId) {
        CurrentUser user = CurrentUsers.require();
        StageSubjectPort port = requirePort(user.loanType(), applicationId);
        StageState state = port.find(applicationId)
            .orElseThrow(() -> new NotFoundException("application", applicationId));

        assertActionAndScope(port, applicationId, user, PipelinePermissions.PIPELINE_HISTORY_VIEW, state);

        List<StageEvent> events = stageEventRepository
            .findByLoanTypeAndApplicationIdOrderBySeqAsc(user.loanType(), applicationId);
        Set<Long> userIds = events.stream().map(StageEvent::getByUserId).collect(Collectors.toSet());
        Map<Long, String> namesById = userIds.isEmpty()
            ? Map.of()
            : userRepository.findAllById(userIds).stream()
                .collect(Collectors.toMap(User::getId, StageEngine::formatUserName));

        return events.stream()
            .map(e -> new StageEventView(
                e.getSeq(),
                e.getKind(),
                e.getFromStage(),
                e.getFromStatus(),
                e.getToStage(),
                e.getToStatus(),
                e.getApplicationStatus(),
                e.getAt().atZone(AppTime.IST).toOffsetDateTime(),
                e.getByUserId(),
                namesById.getOrDefault(e.getByUserId(), "User #" + e.getByUserId()),
                e.getRemarks()))
            .toList();
    }

    private StageSubjectPort requirePort(LoanType loanType, Long applicationId) {
        StageSubjectPort port = ports.get(loanType);
        if (port == null) {
            throw new NotFoundException("application", applicationId);
        }
        return port;
    }

    private static StageState lockActiveApplication(StageSubjectPort port, Long applicationId) {
        StageState state = port.lock(applicationId)
            .orElseThrow(() -> new NotFoundException("application", applicationId));
        if (state.status() == ApplicationStatus.REJECTED || state.status() == ApplicationStatus.DISBURSED) {
            throw new RuleViolationException(
                "APPLICATION_CLOSED", "Application is already closed with status " + state.status());
        }
        return state;
    }

    private Stage authorizeStageCommand(
        StageSubjectPort port,
        Long applicationId,
        CurrentUser user,
        LoanType loanType,
        StageState state,
        String expectedStage
    ) {
        // Spec §8 steps 3-4 then rule 10: the current stage's permission and scope first (403), then the
        // stale-screen check (409). The 409 message does not name the current stage.
        Stage current = stageList.get(loanType, state.currentStage());
        assertActionAndScope(port, applicationId, user, current.getPermissionCode(), state);
        if (!Objects.equals(state.currentStage(), expectedStage)) {
            throw new ConflictException("The application has moved on; reload and try again");
        }
        return current;
    }

    private static void assertGenericCommandAllowed(
        StageSubjectPort port, Stage current, CommandOrigin origin, StageEventKind kind
    ) {
        if (origin == CommandOrigin.GENERIC_ENDPOINT && !port.allowsGenericCommands(current.getCode(), kind)) {
            throw new RuleViolationException(
                "USE_STAGE_ENDPOINT",
                "Generic send-back and reject are disabled at stage " + current.getCode()
                    + "; use the stage endpoint instead");
        }
    }

    private static void assertActionAndScope(
        StageSubjectPort port,
        Long applicationId,
        CurrentUser user,
        String permissionCode,
        StageState state
    ) {
        if (!user.hasAction(permissionCode)) {
            throw new ForbiddenException("Missing permission: " + permissionCode);
        }
        ScopeFilter filter = DataScopes.filter(permissionCode);
        filter.assertBranch(state.branchId());
        if (filter.isOwn() && !port.isInOwnScope(applicationId, user.userId(), state)) {
            throw new ForbiddenException("Access denied outside own scope");
        }
    }

    private StageView applyAndRecord(
        StageSubjectPort port,
        StageRef ref,
        CurrentUser user,
        StageEventKind kind,
        String fromStage,
        StageStatus fromStatus,
        ApplicationStatus fromApplicationStatus,
        StageChange change,
        String remarks
    ) {
        port.apply(ref.applicationId(), change);

        int seq = stageEventRepository.maxSeq(ref.loanType(), ref.applicationId()).orElse(0) + 1;
        StageEvent event = new StageEvent();
        event.setLoanType(ref.loanType());
        event.setApplicationId(ref.applicationId());
        event.setSeq(seq);
        event.setKind(kind);
        event.setFromStage(fromStage);
        event.setFromStatus(fromStatus);
        event.setToStage(change.currentStage());
        event.setToStatus(change.stageStatus());
        event.setApplicationStatus(change.status());
        event.setAt(AppTime.now(clock));
        event.setByUserId(user.userId());
        event.setRemarks(remarks);
        event.setRequestId(MDC.get(RequestIdFilter.MDC_KEY));

        StageEvent saved = stageEventRepository.saveAndFlush(event);
        eventPublisher.publishEvent(new StageMoved(
            ref.loanType(),
            ref.applicationId(),
            saved.getId(),
            kind,
            fromStage,
            fromStatus,
            fromApplicationStatus,
            change.currentStage(),
            change.stageStatus(),
            change.status()));

        return new StageView(ref.applicationId(), change.currentStage(), change.stageStatus(), change.status());
    }

    private static String normalizeOptionalRemarks(String remarks) {
        if (remarks == null) {
            return null;
        }
        String trimmed = remarks.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > MAX_REMARKS_LENGTH) {
            throw new RuleViolationException("VALIDATION_FAILED", "Remarks must be at most 500 characters");
        }
        return trimmed;
    }

    private static String normalizeRequiredReason(String reason) {
        if (reason == null || reason.isBlank()) {
            throw new RuleViolationException("VALIDATION_FAILED", "Reason is required");
        }
        String trimmed = reason.trim();
        if (trimmed.length() > MAX_REMARKS_LENGTH) {
            throw new RuleViolationException("VALIDATION_FAILED", "Reason must be at most 500 characters");
        }
        return trimmed;
    }

    private static String formatUserName(User user) {
        if (user.getLastName() == null || user.getLastName().isBlank()) {
            return user.getFirstName();
        }
        return user.getFirstName() + " " + user.getLastName();
    }
}
