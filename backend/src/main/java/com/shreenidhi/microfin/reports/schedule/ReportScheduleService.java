package com.shreenidhi.microfin.reports.schedule;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ConflictException;
import com.shreenidhi.microfin.common.error.ForbiddenException;
import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.DataScopes;
import com.shreenidhi.microfin.common.security.ScopeFilter;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.audit.AuditEvent;
import com.shreenidhi.microfin.core.audit.AuditLogService;
import com.shreenidhi.microfin.core.audit.domain.AuditAction;
import com.shreenidhi.microfin.core.masters.BranchReadService;
import com.shreenidhi.microfin.core.settings.AppSettings;
import com.shreenidhi.microfin.reports.ReportCode;
import com.shreenidhi.microfin.reports.ReportPermissions;
import com.shreenidhi.microfin.reports.api.ReportScheduleDto;
import com.shreenidhi.microfin.reports.api.ReportScheduleRequest;
import com.shreenidhi.microfin.reports.api.RunNowResponse;
import com.shreenidhi.microfin.reports.api.ToggleScheduleRequest;
import com.shreenidhi.microfin.reports.query.ReportFilterValidator;
import java.sql.SQLIntegrityConstraintViolationException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/** Manages CRUD, toggle, and manual run-now for scheduled report dispatches (T-26 rules 3 and 13). */
@Service
@RequiredArgsConstructor
public class ReportScheduleService {

    private static final DateTimeFormatter HHMM = DateTimeFormatter.ofPattern("HH:mm");

    private final ReportScheduleRepository repository;
    private final BranchReadService branchReadService;
    private final AppSettings appSettings;
    private final AuditLogService auditLogService;
    private final ScheduledReportRunner scheduledReportRunner;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    @Transactional(readOnly = true)
    public List<ReportScheduleDto> list(CurrentUser user, Long branchId, Boolean active) {
        LoanType loanType = requireWorkspace(user);
        ScopeFilter scope = DataScopes.filter(ReportPermissions.SCHEDULE_VIEW);
        if (scope.isOwn()) {
            throw new ForbiddenException("SCOPE_NOT_ALLOWED", "Schedules require ALL or BRANCH scope");
        }
        boolean filterBranches = false;
        Set<Long> allowedBranches = Set.of(-1L);
        if (scope.isBranch()) {
            if (branchId != null && !scope.allowsBranch(branchId)) {
                throw new ForbiddenException("SCOPE_NOT_ALLOWED", "Access denied outside branch scope");
            }
            if (scope.branchIds().isEmpty()) {
                return List.of();
            }
            filterBranches = true;
            allowedBranches = scope.branchIds();
        }
        List<ReportSchedule> entities = repository.listFiltered(
            loanType, branchId, filterBranches, allowedBranches, active);
        return toDtos(entities);
    }

    @Transactional
    public ReportScheduleDto create(CurrentUser user, ReportScheduleRequest req) {
        LoanType loanType = requireWorkspace(user);
        ScopeFilter scope = DataScopes.filter(ReportPermissions.SCHEDULE_MANAGE);
        assertCanManageBranch(scope, req.branchId());

        ValidatedInput in = validateAndNormalize(req);
        long branchKey = in.branchId() != null ? in.branchId() : 0L;
        if (repository.existsDuplicate(in.reportCode(), loanType, branchKey, null)) {
            throw new ConflictException(
                "SCHEDULE_ALREADY_EXISTS",
                "A schedule already exists for " + in.reportCode() + " in that branch");
        }

        LocalDateTime now = AppTime.now(clock);
        ReportSchedule entity = new ReportSchedule();
        applyFields(entity, loanType, in, now, true);

        ReportSchedule saved = saveCheckingDuplicate(entity);
        ReportScheduleDto dto = toDto(saved, branchNameMap(List.of(saved)));
        auditLogService.record(new AuditEvent(
            "sn_core", "report_schedule", saved.getId(), AuditAction.INSERT, null, dto, null));
        return dto;
    }

    @Transactional
    public ReportScheduleDto update(CurrentUser user, Long id, ReportScheduleRequest req) {
        LoanType loanType = requireWorkspace(user);
        ScopeFilter scope = DataScopes.filter(ReportPermissions.SCHEDULE_MANAGE);
        if (scope.isOwn()) {
            throw new ForbiddenException("SCOPE_NOT_ALLOWED", "Schedules require ALL or BRANCH scope");
        }
        ReportSchedule existing = repository.findByIdAndLoanType(id, loanType)
            .orElseThrow(() -> new NotFoundException("ReportSchedule", id));
        assertCanManageBranch(scope, existing.getBranchId());
        assertCanManageBranch(scope, req.branchId());

        if (req.version() == null || !req.version().equals(existing.getVersion())) {
            throw new ConflictException(
                "CONCURRENT_MODIFICATION",
                "Schedule has been modified; reload and try again");
        }

        ValidatedInput in = validateAndNormalize(req);
        long branchKey = in.branchId() != null ? in.branchId() : 0L;
        if (repository.existsDuplicate(in.reportCode(), loanType, branchKey, existing.getId())) {
            throw new ConflictException(
                "SCHEDULE_ALREADY_EXISTS",
                "A schedule already exists for " + in.reportCode() + " in that branch");
        }

        Map<Long, String> branchesBefore = branchNameMap(List.of(existing));
        ReportScheduleDto before = toDto(existing, branchesBefore);
        boolean reactivated = !existing.isActive() && in.active();

        LocalDateTime now = AppTime.now(clock);
        applyFields(existing, loanType, in, now, reactivated || in.active());
        if (reactivated) {
            existing.setRetryCount(0);
        }

        ReportSchedule saved = saveCheckingDuplicate(existing);
        ReportScheduleDto after = toDto(saved, branchNameMap(List.of(saved)));
        auditLogService.record(new AuditEvent(
            "sn_core", "report_schedule", saved.getId(), AuditAction.UPDATE, before, after, null));
        return after;
    }

    @Transactional
    public ReportScheduleDto toggle(CurrentUser user, Long id, ToggleScheduleRequest req) {
        LoanType loanType = requireWorkspace(user);
        ScopeFilter scope = DataScopes.filter(ReportPermissions.SCHEDULE_MANAGE);
        if (scope.isOwn()) {
            throw new ForbiddenException("SCOPE_NOT_ALLOWED", "Schedules require ALL or BRANCH scope");
        }
        ReportSchedule existing = repository.findByIdAndLoanType(id, loanType)
            .orElseThrow(() -> new NotFoundException("ReportSchedule", id));
        assertCanManageBranch(scope, existing.getBranchId());

        if (req == null || req.version() == null || !req.version().equals(existing.getVersion())) {
            throw new ConflictException(
                "CONCURRENT_MODIFICATION",
                "Schedule has been modified; reload and try again");
        }

        Map<Long, String> branches = branchNameMap(List.of(existing));
        ReportScheduleDto before = toDto(existing, branches);
        boolean nextActive = !existing.isActive();
        existing.setActive(nextActive);
        if (nextActive) {
            existing.setRetryCount(0);
            existing.setNextRunAt(NextRunCalculator.nextRunAfter(
                existing.getFrequency(),
                existing.getRunTime(),
                existing.getDayOfWeek(),
                existing.getDayOfMonth(),
                AppTime.now(clock)));
        }

        ReportSchedule saved = repository.saveAndFlush(existing);
        ReportScheduleDto after = toDto(saved, branches);
        auditLogService.record(new AuditEvent(
            "sn_core", "report_schedule", saved.getId(), AuditAction.STATUS, before, after, null));
        return after;
    }

    @Transactional
    public RunNowResponse runNow(CurrentUser user, Long id) {
        LoanType loanType = requireWorkspace(user);
        ScopeFilter scope = DataScopes.filter(ReportPermissions.SCHEDULE_MANAGE);
        if (scope.isOwn()) {
            throw new ForbiddenException("SCOPE_NOT_ALLOWED", "Schedules require ALL or BRANCH scope");
        }
        ReportSchedule schedule = repository.findByIdAndLoanType(id, loanType)
            .orElseThrow(() -> new NotFoundException("ReportSchedule", id));
        assertCanManageBranch(scope, schedule.getBranchId());
        return scheduledReportRunner.runNow(schedule);
    }

    private ReportSchedule saveCheckingDuplicate(ReportSchedule entity) {
        try {
            return repository.saveAndFlush(entity);
        } catch (DataIntegrityViolationException ex) {
            if (!isDuplicateKey(ex)) {
                throw ex;
            }
            throw new ConflictException(
                "SCHEDULE_ALREADY_EXISTS",
                "A schedule already exists for " + entity.getReportCode() + " in that branch");
        }
    }

    /** Only the unique key {@code uk_report_schedule} (MySQL error 1062) is a duplicate; FK/CHECK failures are not. */
    private static boolean isDuplicateKey(Throwable ex) {
        for (Throwable t = ex; t != null; t = t.getCause()) {
            if (t instanceof SQLIntegrityConstraintViolationException sql && sql.getErrorCode() == 1062) {
                return true;
            }
            if (t.getMessage() != null && t.getMessage().contains("uk_report_schedule")) {
                return true;
            }
            if (t.getCause() == t) {
                break;
            }
        }
        return false;
    }

    private ValidatedInput validateAndNormalize(ReportScheduleRequest req) {
        Objects.requireNonNull(req, "request must not be null");
        ReportCode reportCode = ReportCode.parseSchedulable(req.reportCode());
        if (req.branchId() != null && branchReadService.nameOf(req.branchId()).isEmpty()) {
            throw new RuleViolationException("VALIDATION_FAILED", "Unknown branchId: " + req.branchId());
        }
        ScheduleFrequency freq = ScheduleFrequency.parse(req.frequency());
        LocalTime runTime = NextRunCalculator.parseRunTime(req.runTime());
        String dow = NextRunCalculator.normalizeDayOfWeek(freq, req.dayOfWeek());
        Integer dom = NextRunCalculator.normalizeDayOfMonth(freq, req.dayOfMonth());
        String allowedDomains = appSettings.getText(RecipientRules.SETTING_ALLOWED_DOMAINS);
        String recipientsJoined = RecipientRules.normalizeAndValidate(req.recipients(), allowedDomains);
        SchedulePeriod period = SchedulePeriod.resolveFor(reportCode, req.period());

        Integer minDays = null;
        Integer maxDays = null;
        java.math.BigDecimal minOverdue = null;
        if (reportCode == ReportCode.OVERDUE_EMI) {
            if (req.minDaysOverdue() != null || req.maxDaysOverdue() != null || req.minOverdueAmount() != null) {
                var bounds = ReportFilterValidator.validateOverdueBounds(
                    req.minDaysOverdue(), req.maxDaysOverdue(), req.minOverdueAmount());
                minDays = req.minDaysOverdue() != null ? bounds.minDaysOverdue() : null;
                maxDays = bounds.maxDaysOverdue();
                minOverdue = bounds.minOverdueAmount();
            }
        }
        ScheduleFilters filters = new ScheduleFilters(period, minDays, maxDays, minOverdue);
        String filtersJson = objectMapper.writeValueAsString(filters);
        boolean active = req.active() == null || req.active();
        return new ValidatedInput(
            reportCode, req.branchId(), freq, runTime, dow, dom, recipientsJoined, filtersJson, active);
    }

    private static void applyFields(
        ReportSchedule entity,
        LoanType loanType,
        ValidatedInput in,
        LocalDateTime now,
        boolean recomputeNextRun
    ) {
        entity.setReportCode(in.reportCode());
        entity.setLoanType(loanType);
        entity.setBranchId(in.branchId());
        entity.setRecipients(in.recipients());
        entity.setFrequency(in.frequency());
        entity.setRunTime(in.runTime());
        entity.setDayOfWeek(in.dayOfWeek());
        entity.setDayOfMonth(in.dayOfMonth());
        entity.setFiltersJson(in.filtersJson());
        entity.setActive(in.active());
        if (recomputeNextRun || entity.getNextRunAt() == null) {
            entity.setNextRunAt(NextRunCalculator.nextRunAfter(
                in.frequency(), in.runTime(), in.dayOfWeek(), in.dayOfMonth(), now));
        }
    }

    private static void assertCanManageBranch(ScopeFilter scope, Long branchId) {
        if (scope.isOwn()) {
            throw new ForbiddenException("SCOPE_NOT_ALLOWED", "Schedules require ALL or BRANCH scope");
        }
        if (scope.isBranch()) {
            if (branchId == null || !scope.allowsBranch(branchId)) {
                throw new ForbiddenException(
                    "SCOPE_NOT_ALLOWED",
                    "BRANCH scope cannot manage schedules for all branches or foreign branches");
            }
        }
    }

    private static LoanType requireWorkspace(CurrentUser user) {
        if (user == null || user.loanType() == null) {
            throw new ForbiddenException("Active workspace is required");
        }
        return user.loanType();
    }

    private List<ReportScheduleDto> toDtos(List<ReportSchedule> entities) {
        Map<Long, String> branchNames = branchNameMap(entities);
        return entities.stream().map(e -> toDto(e, branchNames)).toList();
    }

    private Map<Long, String> branchNameMap(List<ReportSchedule> entities) {
        Set<Long> ids = new HashSet<>();
        for (ReportSchedule e : entities) {
            if (e.getBranchId() != null) {
                ids.add(e.getBranchId());
            }
        }
        return branchReadService.namesOf(ids);
    }

    private ReportScheduleDto toDto(ReportSchedule e, Map<Long, String> branchNames) {
        ScheduleFilters filters = scheduledReportRunner.readFilters(e);
        String branchName = e.getBranchId() == null
            ? "All branches"
            : branchNames.getOrDefault(e.getBranchId(), "Branch #" + e.getBranchId());
        return new ReportScheduleDto(
            e.getId(),
            e.getReportCode(),
            e.getLoanType(),
            e.getBranchId(),
            branchName,
            e.getFrequency(),
            e.getRunTime().format(HHMM),
            e.getDayOfWeek(),
            e.getDayOfMonth(),
            RecipientRules.splitStored(e.getRecipients()),
            filters.effectivePeriod(e.getReportCode()),
            filters.minDaysOverdue(),
            filters.maxDaysOverdue(),
            filters.minOverdueAmount(),
            e.isActive(),
            e.getLastRunAt(),
            e.getNextRunAt(),
            e.getRetryCount(),
            e.getVersion());
    }

    private record ValidatedInput(
        ReportCode reportCode,
        Long branchId,
        ScheduleFrequency frequency,
        LocalTime runTime,
        String dayOfWeek,
        Integer dayOfMonth,
        String recipients,
        String filtersJson,
        boolean active
    ) {
    }
}
