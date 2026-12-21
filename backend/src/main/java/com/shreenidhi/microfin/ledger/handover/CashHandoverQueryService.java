package com.shreenidhi.microfin.ledger.handover;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.FieldValidationError;
import com.shreenidhi.microfin.common.error.FieldValidationException;
import com.shreenidhi.microfin.common.error.ForbiddenException;
import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.common.money.Money;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.security.ScopeFilter;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.identity.StaffReadService;
import com.shreenidhi.microfin.core.identity.StaffReadService.StaffRef;
import com.shreenidhi.microfin.core.masters.BranchReadService;
import com.shreenidhi.microfin.core.settings.AppSettings;
import com.shreenidhi.microfin.ledger.LedgerRepositories;
import com.shreenidhi.microfin.ledger.LedgerRepositorySet;
import com.shreenidhi.microfin.ledger.domain.CashHandoverBase;
import com.shreenidhi.microfin.ledger.domain.HandoverStatus;
import com.shreenidhi.microfin.ledger.domain.JournalEntryBase;
import com.shreenidhi.microfin.ledger.domain.JournalEntryType;
import com.shreenidhi.microfin.ledger.handover.api.AgentTodayRow;
import com.shreenidhi.microfin.ledger.handover.api.CashReceiptItem;
import com.shreenidhi.microfin.ledger.handover.api.HandoverDetail;
import com.shreenidhi.microfin.ledger.handover.api.HandoverRow;
import com.shreenidhi.microfin.ledger.handover.api.MyCashResponse;
import com.shreenidhi.microfin.ledger.handover.api.ShortfallRow;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Read queries for agent cash in hand, branch today view, shortfalls, and history (T-37 rules 15–18). */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CashHandoverQueryService {

    private static final int MAX_HISTORY_SPAN_DAYS = 366;
    private static final int DEFAULT_HISTORY_DAYS = 30;
    private static final String COLLECTION_RECORD_ACTION = "collection.record";

    private final LedgerRepositories ledgerRepositories;
    private final CashInHand cashInHand;
    private final AppSettings appSettings;
    private final StaffReadService staffReadService;
    private final BranchReadService branchReadService;
    private final Clock clock;

    public MyCashResponse mine(LoanType loanType, CurrentUser user) {
        Objects.requireNonNull(user, "user must not be null");
        if (loanType == null) {
            throw new ForbiddenException("Active workspace is required");
        }
        CashHandoverSupport.resolveScope(user, CashHandoverPermissions.CASH_HANDOVER_VIEW);

        LocalDate today = AppTime.today(clock);
        Long agentId = user.userId();
        LedgerRepositorySet repos = ledgerRepositories.forType(loanType);

        BigDecimal opening = cashInHand.inSchema(loanType, agentId, today.minusDays(1));
        BigDecimal collected = cashInHand.onDate(loanType, agentId, today);
        BigDecimal workspaceCash = Money.scale(opening.add(collected));
        BigDecimal totalCash = cashInHand.total(agentId, today);
        BigDecimal limit = Money.scale(appSettings.getDecimal(CashLimitGuard.SETTING_KEY));
        boolean overLimit = limit.compareTo(BigDecimal.ZERO) > 0 && totalCash.compareTo(limit) > 0;

        Optional<? extends CashHandoverBase> todayOpt = repos.handovers()
            .findByAgentUserIdAndHandoverDate(agentId, today);
        HandoverRow todayRow = null;
        if (todayOpt.isPresent()) {
            CashHandoverBase row = todayOpt.get();
            Set<Long> staffIds = new HashSet<>();
            staffIds.add(agentId);
            if (row.getReceivedBy() != null) {
                staffIds.add(row.getReceivedBy());
            }
            Map<Long, String> staffNames = staffReadService.displayNames(staffIds);
            Map<Long, String> branchNames = branchReadService.namesOf(Set.of(row.getBranchId()));
            todayRow = CashHandoverSupport.toHandoverRow(row, today, opening, collected, staffNames, branchNames);
        }

        List<CashReceiptItem> receipts = CashHandoverSupport.loadCashReceipts(repos, agentId, today);
        List<Long> branchIds = user.branchIds().stream().sorted().toList();

        return new MyCashResponse(
            today,
            branchIds,
            workspaceCash,
            totalCash,
            limit,
            overLimit,
            opening,
            collected,
            todayRow,
            receipts
        );
    }

    public List<AgentTodayRow> today(LoanType loanType, Long branchId, CurrentUser user) {
        Objects.requireNonNull(user, "user must not be null");
        if (loanType == null) {
            throw new ForbiddenException("Active workspace is required");
        }
        ScopeFilter scope = CashHandoverSupport.resolveScope(user, CashHandoverPermissions.CASH_HANDOVER_VIEW);
        if (scope.isOwn()) {
            throw new ForbiddenException("Today's branch agent view is not available with OWN scope");
        }
        if (branchId == null) {
            throw new FieldValidationException(List.of(
                new FieldValidationError("branchId", "REQUIRED", "branchId is required")));
        }
        scope.assertBranch(branchId);

        LocalDate today = AppTime.today(clock);
        LedgerRepositorySet repos = ledgerRepositories.forType(loanType);

        List<StaffRef> holders = staffReadService.activeHoldersInBranch(
            loanType, COLLECTION_RECORD_ACTION, branchId);
        List<? extends CashHandoverBase> todayRows = repos.handovers().findByBranchIdAndHandoverDate(branchId, today);

        Set<Long> agentIds = new LinkedHashSet<>();
        for (StaffRef ref : holders) {
            agentIds.add(ref.id());
        }
        Map<Long, CashHandoverBase> rowByAgent = new HashMap<>();
        Set<Long> staffIdsToResolve = new HashSet<>();
        Set<Long> branchIdsToResolve = new HashSet<>();
        branchIdsToResolve.add(branchId);
        for (CashHandoverBase row : todayRows) {
            agentIds.add(row.getAgentUserId());
            rowByAgent.put(row.getAgentUserId(), row);
            staffIdsToResolve.add(row.getAgentUserId());
            if (row.getReceivedBy() != null) {
                staffIdsToResolve.add(row.getReceivedBy());
            }
            branchIdsToResolve.add(row.getBranchId());
        }
        staffIdsToResolve.addAll(agentIds);

        if (agentIds.isEmpty()) {
            return List.of();
        }

        Map<Long, String> staffNames = staffReadService.displayNames(staffIdsToResolve);
        Map<Long, String> branchNames = branchReadService.namesOf(branchIdsToResolve);
        BigDecimal limit = Money.scale(appSettings.getDecimal(CashLimitGuard.SETTING_KEY));
        boolean canConfirmBranch = user.scopeOf(CashHandoverPermissions.CASH_HANDOVER_CONFIRM)
            .map(s -> s == DataScope.ALL || (s == DataScope.BRANCH && user.branchIds().contains(branchId)))
            .orElse(false);

        BigDecimal zero = Money.scale(BigDecimal.ZERO);
        Map<Long, BigDecimal> openingByAgent = cashInHand.byAgentMap(loanType, today.minusDays(1));
        Map<Long, BigDecimal> collectedByAgent = cashInHand.onDateByAgentMap(loanType, today);
        Map<Long, BigDecimal> totalByAgent = cashInHand.totalByAgentMap(today);

        List<AgentTodayRow> result = new ArrayList<>(agentIds.size());
        for (Long agentId : agentIds) {
            BigDecimal opening = openingByAgent.getOrDefault(agentId, zero);
            BigDecimal collected = collectedByAgent.getOrDefault(agentId, zero);
            BigDecimal expected = Money.scale(opening.add(collected));
            BigDecimal totalCash = totalByAgent.getOrDefault(agentId, zero);
            boolean overLimit = limit.compareTo(BigDecimal.ZERO) > 0 && totalCash.compareTo(limit) > 0;

            CashHandoverBase existing = rowByAgent.get(agentId);
            HandoverRow handoverRow = existing == null
                ? null
                : CashHandoverSupport.toHandoverRow(existing, today, opening, collected, staffNames, branchNames);

            boolean canConfirm = canConfirmBranch
                && !agentId.equals(user.userId())
                && (existing == null || existing.getStatus() == HandoverStatus.OPEN)
                && expected.compareTo(BigDecimal.ZERO) > 0;

            result.add(new AgentTodayRow(
                agentId,
                staffNames.getOrDefault(agentId, ""),
                opening,
                collected,
                expected,
                totalCash,
                limit,
                overLimit,
                handoverRow,
                canConfirm
            ));
        }

        result.sort(Comparator
            .comparing(AgentTodayRow::agentName, String.CASE_INSENSITIVE_ORDER)
            .thenComparing(AgentTodayRow::agentUserId));
        return List.copyOf(result);
    }

    public List<ShortfallRow> shortfalls(LoanType loanType, Long branchId, CurrentUser user) {
        Objects.requireNonNull(user, "user must not be null");
        if (loanType == null) {
            throw new ForbiddenException("Active workspace is required");
        }
        ScopeFilter scope = CashHandoverSupport.resolveScope(user, CashHandoverPermissions.CASH_HANDOVER_VIEW);
        LocalDate today = AppTime.today(clock);
        LedgerRepositorySet repos = ledgerRepositories.forType(loanType);

        Collection<Long> branchFilter;
        if (scope.isOwn()) {
            branchFilter = branchId == null ? null : Set.of(branchId);
        } else {
            ScopeFilter effective = scope.narrowToBranch(branchId);
            branchFilter = effective.isAll() ? null : effective.branchParam();
        }

        List<? extends CashHandoverBase> latest = repos.handovers().latestPerAgent(branchFilter);
        Map<Long, BigDecimal> cashTodayByAllAgents = cashInHand.byAgentMap(loanType, today);
        BigDecimal zero = Money.scale(BigDecimal.ZERO);
        List<CashHandoverBase> candidates = new ArrayList<>();
        Map<Long, BigDecimal> cashTodayByAgent = new HashMap<>();

        for (CashHandoverBase row : latest) {
            if (row.getStatus() != HandoverStatus.SHORT) {
                continue;
            }
            if (scope.isOwn() && !row.getAgentUserId().equals(user.userId())) {
                continue;
            }
            BigDecimal cashToday = cashTodayByAllAgents.getOrDefault(row.getAgentUserId(), zero);
            if (cashToday.compareTo(BigDecimal.ZERO) > 0) {
                candidates.add(row);
                cashTodayByAgent.put(row.getAgentUserId(), cashToday);
            }
        }

        if (candidates.isEmpty()) {
            return List.of();
        }

        Map<Long, String> staffNames = staffReadService.displayNames(collectStaffIds(candidates));
        Map<Long, String> branchNames = branchReadService.namesOf(collectBranchIds(candidates));

        return candidates.stream()
            .map(row -> {
                HandoverRow base = CashHandoverSupport.toHandoverRow(
                    row, today, null, null, staffNames, branchNames);
                long daysSince = ChronoUnit.DAYS.between(row.getHandoverDate(), today);
                return new ShortfallRow(
                    base.id(),
                    base.handoverDate(),
                    base.agentUserId(),
                    base.agentName(),
                    base.branchId(),
                    base.branchName(),
                    base.openingBalance(),
                    base.cashCollected(),
                    base.expected(),
                    base.declaredAmount(),
                    base.declaredAt(),
                    base.cashHanded(),
                    base.shortfall(),
                    base.status(),
                    base.receivedBy(),
                    base.receivedByName(),
                    base.receivedAt(),
                    base.remarks(),
                    base.lapsed(),
                    cashTodayByAgent.get(row.getAgentUserId()),
                    daysSince
                );
            })
            .sorted(Comparator.comparing(ShortfallRow::shortfall).reversed()
                .thenComparing(ShortfallRow::handoverDate))
            .toList();
    }

    public Page<HandoverRow> history(
        LoanType loanType,
        LocalDate from,
        LocalDate to,
        HandoverStatus status,
        Long branchId,
        Long agentUserId,
        int page,
        int size,
        CurrentUser user
    ) {
        Objects.requireNonNull(user, "user must not be null");
        if (loanType == null) {
            throw new ForbiddenException("Active workspace is required");
        }
        ScopeFilter scope = CashHandoverSupport.resolveScope(user, CashHandoverPermissions.CASH_HANDOVER_VIEW);

        LocalDate today = AppTime.today(clock);
        LocalDate effectiveTo = to != null ? to : today;
        LocalDate effectiveFrom = from != null ? from : effectiveTo.minusDays(DEFAULT_HISTORY_DAYS);

        List<FieldValidationError> errors = new ArrayList<>();
        if (effectiveFrom.isAfter(effectiveTo)) {
            errors.add(new FieldValidationError("from", "RANGE", "from date must not be after to date"));
        } else if (ChronoUnit.DAYS.between(effectiveFrom, effectiveTo) > MAX_HISTORY_SPAN_DAYS) {
            errors.add(new FieldValidationError("to", "RANGE", "Date range cannot exceed 366 days"));
        }
        if (page < 0) {
            errors.add(new FieldValidationError("page", "MIN", "page must be >= 0"));
        }
        if (size < 1 || size > 100) {
            errors.add(new FieldValidationError("size", "SIZE", "size must be between 1 and 100"));
        }
        if (!errors.isEmpty()) {
            throw new FieldValidationException(errors);
        }

        Collection<Long> branchFilter;
        Long effectiveAgentId;
        if (scope.isOwn()) {
            branchFilter = branchId == null ? null : Set.of(branchId);
            effectiveAgentId = (agentUserId != null && !agentUserId.equals(user.userId())) ? -1L : user.userId();
        } else {
            ScopeFilter effective = scope.narrowToBranch(branchId);
            branchFilter = effective.isAll() ? null : effective.branchParam();
            effectiveAgentId = agentUserId;
        }

        LedgerRepositorySet repos = ledgerRepositories.forType(loanType);
        PageRequest pageable = PageRequest.of(
            page, size, Sort.by(Sort.Order.desc("handoverDate"), Sort.Order.desc("id")));
        Page<? extends CashHandoverBase> rows = repos.handovers().search(
            effectiveFrom, effectiveTo, status, branchFilter, effectiveAgentId, pageable);

        Map<Long, String> staffNames = staffReadService.displayNames(collectStaffIds(rows.getContent()));
        Map<Long, String> branchNames = branchReadService.namesOf(collectBranchIds(rows.getContent()));

        return rows.map(row -> CashHandoverSupport.toHandoverRow(row, today, null, null, staffNames, branchNames));
    }

    public HandoverDetail detail(LoanType loanType, Long id, CurrentUser user) {
        Objects.requireNonNull(user, "user must not be null");
        if (loanType == null) {
            throw new ForbiddenException("Active workspace is required");
        }
        ScopeFilter scope = CashHandoverSupport.resolveScope(user, CashHandoverPermissions.CASH_HANDOVER_VIEW);
        LedgerRepositorySet repos = ledgerRepositories.forType(loanType);

        CashHandoverBase row = repos.handovers().findById(id)
            .orElseThrow(() -> new NotFoundException("CashHandover", id));
        if (scope.isBranch() && !scope.allowsBranch(row.getBranchId())) {
            throw new NotFoundException("CashHandover", id);
        }
        if (scope.isOwn() && !row.getAgentUserId().equals(user.userId())) {
            throw new NotFoundException("CashHandover", id);
        }

        LocalDate today = AppTime.today(clock);
        Map<Long, String> staffNames = staffReadService.displayNames(collectStaffIds(List.of(row)));
        Map<Long, String> branchNames = branchReadService.namesOf(collectBranchIds(List.of(row)));

        BigDecimal liveOpening = null;
        BigDecimal liveCollected = null;
        if (row.getStatus() == HandoverStatus.OPEN && row.getHandoverDate().equals(today)) {
            liveOpening = cashInHand.inSchema(loanType, row.getAgentUserId(), today.minusDays(1));
            liveCollected = cashInHand.onDate(loanType, row.getAgentUserId(), today);
        }

        HandoverRow handoverRow = CashHandoverSupport.toHandoverRow(
            row, today, liveOpening, liveCollected, staffNames, branchNames);
        List<CashReceiptItem> receipts = CashHandoverSupport.loadCashReceipts(
            repos, row.getAgentUserId(), row.getHandoverDate());
        Long journalEntryId = repos.journalEntries()
            .findBySourceTableAndSourceIdAndEntryType("cash_handover", row.getId(), JournalEntryType.HANDOVER)
            .map(JournalEntryBase::getId)
            .orElse(null);

        return new HandoverDetail(handoverRow, receipts, journalEntryId);
    }

    private static Set<Long> collectStaffIds(Collection<? extends CashHandoverBase> rows) {
        Set<Long> ids = new HashSet<>();
        for (CashHandoverBase row : rows) {
            ids.add(row.getAgentUserId());
            if (row.getReceivedBy() != null) {
                ids.add(row.getReceivedBy());
            }
        }
        return ids;
    }

    private static Set<Long> collectBranchIds(Collection<? extends CashHandoverBase> rows) {
        return rows.stream().map(CashHandoverBase::getBranchId).collect(Collectors.toSet());
    }
}
