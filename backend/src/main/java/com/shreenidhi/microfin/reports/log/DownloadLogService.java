package com.shreenidhi.microfin.reports.log;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ForbiddenException;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.common.reports.DownloadLogPort;
import com.shreenidhi.microfin.common.reports.ReportDatasourceContext;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.CurrentUsers;
import com.shreenidhi.microfin.common.security.DataScopes;
import com.shreenidhi.microfin.common.security.JobActor;
import com.shreenidhi.microfin.common.security.ScopeFilter;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.identity.StaffReadService;
import com.shreenidhi.microfin.core.masters.BranchReadService;
import com.shreenidhi.microfin.reports.ReportCode;
import com.shreenidhi.microfin.reports.ReportPermissions;
import com.shreenidhi.microfin.reports.api.DownloadLogRow;
import jakarta.persistence.criteria.Predicate;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/** Records and lists immutable entries in {@code sn_core.report_download_log} (T-26 rules 3 and 12). */
@Service
public class DownloadLogService implements DownloadLogPort {

    private static final int DEFAULT_PAGE_SIZE = 20;
    private static final int MAX_PAGE_SIZE = 100;
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };

    private final ReportDownloadLogRepository repository;
    private final StaffReadService staffReadService;
    private final BranchReadService branchReadService;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final TransactionTemplate requiresNewTx;

    public DownloadLogService(
        ReportDownloadLogRepository repository,
        StaffReadService staffReadService,
        BranchReadService branchReadService,
        ObjectMapper objectMapper,
        Clock clock,
        PlatformTransactionManager txManager
    ) {
        this.repository = repository;
        this.staffReadService = staffReadService;
        this.branchReadService = branchReadService;
        this.objectMapper = objectMapper;
        this.clock = clock;
        TransactionTemplate tmpl = new TransactionTemplate(txManager);
        tmpl.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.requiresNewTx = tmpl;
    }

    @Override
    public void record(
        String rawReportCode,
        LoanType loanType,
        String rawFormat,
        Long branchId,
        int rowCount,
        Map<String, Object> filters
    ) {
        Objects.requireNonNull(loanType, "loanType must not be null");
        ReportCode reportCode = ReportCode.parseAny(rawReportCode);
        DownloadFormat format = DownloadFormat.parse(rawFormat);
        Long actorId = resolveActor(format);
        String filtersJson = serializeFilters(filters);

        // Execute strictly on the primary pool in its own REQUIRES_NEW transaction so even when called
        // inside an @OnReportDatasource method (T-21 exports), log writes never route to sn_report.
        try (ReportDatasourceContext.Scope ignored = ReportDatasourceContext.enterPrimary()) {
            requiresNewTx.executeWithoutResult(status -> {
                ReportDownloadLog entry = new ReportDownloadLog();
                entry.setUserId(actorId);
                entry.setReportCode(reportCode);
                entry.setLoanType(loanType);
                entry.setBranchId(branchId);
                entry.setFormat(format);
                entry.setFiltersJson(filtersJson);
                entry.setRowCount(Math.max(0, rowCount));
                entry.setAt(AppTime.now(clock));
                repository.saveAndFlush(entry);
            });
        }
    }

    @Transactional(readOnly = true)
    public Page<DownloadLogRow> list(
        CurrentUser user,
        String rawReportCode,
        String rawFormat,
        LocalDate from,
        LocalDate to,
        int page,
        int size
    ) {
        Objects.requireNonNull(user, "user must not be null");
        if (user.loanType() == null) {
            throw new ForbiddenException("Active workspace is required");
        }
        ScopeFilter scope = DataScopes.filter(ReportPermissions.DOWNLOAD_LOG_VIEW);
        ReportCode reportCode = rawReportCode != null && !rawReportCode.isBlank()
            ? ReportCode.parseAny(rawReportCode)
            : null;
        DownloadFormat format = rawFormat != null && !rawFormat.isBlank()
            ? DownloadFormat.parse(rawFormat)
            : null;
        if (from != null && to != null && from.isAfter(to)) {
            throw new RuleViolationException("INVALID_FILTER", "from must not be after to");
        }
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new RuleViolationException("INVALID_FILTER", "Invalid page or size");
        }

        int effectiveSize = size > 0 ? Math.min(size, MAX_PAGE_SIZE) : DEFAULT_PAGE_SIZE;
        PageRequest pageable = PageRequest.of(page, effectiveSize, Sort.by(Sort.Direction.DESC, "at", "id"));

        Specification<ReportDownloadLog> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("loanType"), user.loanType()));
            if (reportCode != null) {
                predicates.add(cb.equal(root.get("reportCode"), reportCode));
            }
            if (format != null) {
                predicates.add(cb.equal(root.get("format"), format));
            }
            if (from != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("at"), from.atStartOfDay()));
            }
            if (to != null) {
                predicates.add(cb.lessThan(root.get("at"), to.plusDays(1).atStartOfDay()));
            }
            if (scope.isOwn()) {
                predicates.add(cb.equal(root.get("userId"), scope.userId()));
            } else if (scope.isBranch()) {
                Predicate ownRows = cb.equal(root.get("userId"), scope.userId());
                if (scope.branchIds().isEmpty()) {
                    predicates.add(ownRows);
                } else {
                    predicates.add(cb.or(ownRows, root.get("branchId").in(scope.branchIds())));
                }
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };

        Page<ReportDownloadLog> entityPage = repository.findAll(spec, pageable);
        if (entityPage.isEmpty()) {
            return Page.empty(pageable);
        }

        Set<Long> userIds = entityPage.getContent().stream().map(ReportDownloadLog::getUserId).collect(Collectors.toSet());
        Set<Long> branchIds = entityPage.getContent().stream()
            .map(ReportDownloadLog::getBranchId)
            .filter(Objects::nonNull)
            .collect(Collectors.toSet());
        Map<Long, String> userNames = staffReadService.displayNames(userIds);
        Map<Long, String> branchNames = branchReadService.namesOf(branchIds);

        List<DownloadLogRow> rows = entityPage.getContent().stream()
            .map(e -> new DownloadLogRow(
                e.getId(),
                e.getAt(),
                e.getUserId(),
                e.getUserId() == SystemUser.ID ? "System" : userNames.getOrDefault(e.getUserId(), "User #" + e.getUserId()),
                e.getReportCode(),
                e.getLoanType(),
                e.getFormat(),
                e.getBranchId(),
                e.getBranchId() == null ? null : branchNames.getOrDefault(e.getBranchId(), "Branch #" + e.getBranchId()),
                e.getRowCount(),
                deserializeFilters(e.getFiltersJson())))
            .toList();

        return new PageImpl<>(rows, pageable, entityPage.getTotalElements());
    }

    private static Long resolveActor(DownloadFormat format) {
        return CurrentUsers.find().map(CurrentUser::userId)
            .or(JobActor::get)
            .orElse(format == DownloadFormat.EMAIL ? SystemUser.ID : null);
    }

    private String serializeFilters(Map<String, Object> raw) {
        if (raw == null || raw.isEmpty()) {
            return "{}";
        }
        Map<String, Object> safe = new LinkedHashMap<>();
        raw.forEach((k, v) -> {
            if (!"q".equalsIgnoreCase(k) && v != null) {
                safe.put(k, v);
            }
        });
        return objectMapper.writeValueAsString(safe);
    }

    private Map<String, Object> deserializeFilters(String json) {
        if (json == null || json.isBlank()) {
            return Collections.emptyMap();
        }
        return objectMapper.readValue(json, MAP_TYPE);
    }
}
