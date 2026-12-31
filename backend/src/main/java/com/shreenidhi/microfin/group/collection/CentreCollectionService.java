package com.shreenidhi.microfin.group.collection;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ApiException;
import com.shreenidhi.microfin.common.error.FieldValidationError;
import com.shreenidhi.microfin.common.error.FieldValidationException;
import com.shreenidhi.microfin.common.error.ForbiddenException;
import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.common.money.Money;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.CurrentUsers;
import com.shreenidhi.microfin.common.security.DataScopes;
import com.shreenidhi.microfin.common.security.ScopeFilter;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.identity.StaffReadService;
import com.shreenidhi.microfin.core.identity.StaffReadService.StaffRef;
import com.shreenidhi.microfin.core.masters.BranchReadService;
import com.shreenidhi.microfin.core.settings.LookupService;
import com.shreenidhi.microfin.core.settings.api.LookupValueDto;
import com.shreenidhi.microfin.group.centres.domain.Centre;
import com.shreenidhi.microfin.group.centres.domain.CentreAgent;
import com.shreenidhi.microfin.group.centres.domain.CentreAgentRepository;
import com.shreenidhi.microfin.group.centres.domain.CentreMember;
import com.shreenidhi.microfin.group.centres.domain.CentreMemberRepository;
import com.shreenidhi.microfin.group.centres.domain.CentreRepository;
import com.shreenidhi.microfin.group.centres.domain.MeetingDay;
import com.shreenidhi.microfin.group.collection.api.CentreCollectionItemRequest;
import com.shreenidhi.microfin.group.collection.api.CentreCollectionLoanRow;
import com.shreenidhi.microfin.group.collection.api.CentreCollectionRequest;
import com.shreenidhi.microfin.group.collection.api.CentreCollectionSheetResponse;
import com.shreenidhi.microfin.group.collection.api.CentreCollectionSubmitResponse;
import com.shreenidhi.microfin.group.collection.api.CentreCollectionSummaryRow;
import com.shreenidhi.microfin.ledger.collection.CollectionFilterSupport;
import com.shreenidhi.microfin.ledger.collection.CollectionQueryService;
import com.shreenidhi.microfin.ledger.collection.api.DueLoanRow;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanAccount;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanAccountRepository;
import com.shreenidhi.microfin.ledger.handover.CashInHand;
import com.shreenidhi.microfin.ledger.posting.CollectionPermissions;
import com.shreenidhi.microfin.ledger.posting.PostingService;
import com.shreenidhi.microfin.ledger.posting.PostingSupport;
import com.shreenidhi.microfin.ledger.posting.ReceiptCommand;
import com.shreenidhi.microfin.ledger.posting.api.ReceiptResponse;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Query and atomic bulk-receipt service for the Group Centre Collection Sheet (T-53, B5).
 *
 * <p>Reuses {@link CollectionQueryService#dueRowsForLoans} for per-loan dues/status parity with T-20 and
 * routes every receipt write strictly through {@link PostingService#postReceipt} in ascending
 * {@code loanId} order.
 */
@Service
@RequiredArgsConstructor
public class CentreCollectionService {

    private static final int CHUNK_SIZE = 500;
    private static final java.util.Set<LoanStatus> OPEN_STATUSES = java.util.EnumSet.of(
        LoanStatus.ACTIVE, LoanStatus.OVERDUE, LoanStatus.NPA);
    private static final String CENTRE_NOT_FOUND_CODE = "CENTRE_NOT_FOUND";
    private static final String CENTRE_NOT_FOUND_MSG = "Centre not found";

    private final EntityManager entityManager;
    private final CentreRepository centreRepository;
    private final CentreAgentRepository centreAgentRepository;
    private final CentreMemberRepository centreMemberRepository;
    private final GroupLoanAccountRepository groupLoanAccountRepository;
    private final CollectionQueryService collectionQueryService;
    private final PostingService postingService;
    private final CashInHand cashInHand;
    private final BranchReadService branchReadService;
    private final StaffReadService staffReadService;
    private final LookupService lookupService;
    private final Clock clock;

    @Transactional(readOnly = true)
    public Page<CentreCollectionSummaryRow> listCentres(
        String q,
        Long branchId,
        String meetingDay,
        boolean includeInactive,
        int page,
        int size
    ) {
        ScopeFilter scope = DataScopes.filter(CentreCollectionPermissions.VIEW);
        CollectionFilterSupport.validatePageParams(page, size);
        String normalizedQ = CollectionFilterSupport.validateSearchQuery(q);
        LocalDate today = AppTime.today(clock);
        Set<String> meetingDayCodes = resolveMeetingDayCodes(meetingDay, today);

        if (scope.isBranch()) {
            if (branchId != null && !scope.allowsBranch(branchId)) {
                throw new ForbiddenException("SCOPE_NOT_ALLOWED", "Branch is outside your data scope");
            }
            if (scope.branchIds().isEmpty()) {
                return Page.empty(PageRequest.of(page, size));
            }
        }

        Page<Long> idPage = queryCentreIds(scope, branchId, meetingDayCodes, normalizedQ, includeInactive, page, size);
        if (idPage.isEmpty()) {
            return Page.empty(idPage.getPageable());
        }

        List<Long> pagedIds = idPage.getContent();
        Map<Long, Centre> centresById = centreRepository.findAllById(pagedIds).stream()
            .collect(Collectors.toMap(Centre::getId, c -> c));

        Map<Long, String> branchNames = branchReadService.namesOf(
            centresById.values().stream().map(Centre::getBranchId).collect(Collectors.toSet()));

        Map<Long, CentreAgent> openAgents = centreAgentRepository.findByCentreIdInAndEndDateIsNull(pagedIds).stream()
            .collect(Collectors.toMap(CentreAgent::getCentreId, a -> a, (a, b) -> a));
        Set<Long> agentIds = openAgents.values().stream()
            .map(CentreAgent::getAgentUserId)
            .collect(Collectors.toSet());
        Map<Long, String> agentNames = staffReadService.displayNames(agentIds);

        Map<Long, Integer> activeMemberCounts = new HashMap<>();
        for (Object[] row : centreMemberRepository.countActiveByCentreIdIn(pagedIds)) {
            activeMemberCounts.put(((Number) row[0]).longValue(), ((Number) row[1]).intValue());
        }

        Map<Long, List<DueLoanRow>> dueRowsByCentre = loadDueRowsByCentre(pagedIds, today);

        List<CentreCollectionSummaryRow> rows = new ArrayList<>(pagedIds.size());
        for (Long id : pagedIds) {
            Centre centre = centresById.get(id);
            if (centre == null) {
                continue;
            }
            CentreAgent openAgent = openAgents.get(id);
            Long agentId = openAgent != null ? openAgent.getAgentUserId() : null;
            CentreTotals totals = CentreTotals.fromRows(dueRowsByCentre.getOrDefault(id, List.of()));
            rows.add(new CentreCollectionSummaryRow(
                centre.getId(),
                centre.getCentreNumber(),
                centre.getName(),
                centre.getBranchId(),
                branchNames.getOrDefault(centre.getBranchId(), ""),
                centre.getMeetingDay(),
                centre.getMeetingTime(),
                centre.getMeetingPlace(),
                centre.getStatus(),
                agentId,
                agentId != null ? agentNames.getOrDefault(agentId, "") : null,
                activeMemberCounts.getOrDefault(id, 0),
                totals.openLoanCount(),
                (int) totals.loansDueCount(),
                (int) totals.loansCollectedTodayCount(),
                totals.todayEmiDue(),
                totals.overdueEarlierDue(),
                totals.penaltyDue(),
                totals.totalDue(),
                totals.collectedToday()
            ));
        }

        return new PageImpl<>(rows, idPage.getPageable(), idPage.getTotalElements());
    }

    @Transactional(readOnly = true)
    public CentreCollectionSheetResponse getSheet(Long centreId) {
        CurrentUser user = CurrentUsers.require();
        ScopeFilter scope = DataScopes.filter(CentreCollectionPermissions.VIEW);
        Centre centre = loadAuthorizedCentre(centreId, scope, null);
        LocalDate today = AppTime.today(clock);

        String branchName = branchReadService.nameOf(centre.getBranchId()).orElse("");
        CentreAgent openAgent = centreAgentRepository.findByCentreIdAndEndDateIsNull(centreId).orElse(null);
        Long agentId = openAgent != null ? openAgent.getAgentUserId() : null;
        String agentName = agentId != null
            ? staffReadService.displayNames(Set.of(agentId)).getOrDefault(agentId, "")
            : null;

        List<CentreMember> activeMembers = centreMemberRepository
            .findByCentreIdAndLeftOnIsNullOrderByLeaderDescJoinedOnAscIdAsc(centreId);
        Set<Long> leaderMemberIds = activeMembers.stream()
            .filter(CentreMember::isLeader)
            .map(CentreMember::getMemberId)
            .collect(Collectors.toSet());

        List<DueLoanRow> dueRows = loadDueRowsByCentre(List.of(centreId), today)
            .getOrDefault(centreId, List.of());

        List<CentreCollectionLoanRow> sheetRows = dueRows.stream()
            .map(r -> toSheetRow(r, leaderMemberIds.contains(r.borrowerId())))
            .sorted(Comparator
                .comparing(CentreCollectionLoanRow::leader).reversed()
                .thenComparing(CentreCollectionLoanRow::borrowerName, Comparator.nullsLast(String::compareToIgnoreCase))
                .thenComparing(CentreCollectionLoanRow::loanNumber))
            .toList();

        CentreTotals totals = CentreTotals.fromRows(dueRows);
        BigDecimal cashByMe = cashInHand.onDate(LoanType.GROUP, user.userId(), today);

        List<LookupValueDto> paymentModes;
        try {
            paymentModes = lookupService.values("PAYMENT_MODE", false);
        } catch (NotFoundException ex) {
            paymentModes = List.of();
        }

        List<StaffRef> collectors = List.of();
        if (!scope.isOwn() && user.scopeOf(CollectionPermissions.COLLECTION_RECORD_FOR_OTHER).isPresent()) {
            collectors = staffReadService.activeHoldersInBranch(
                LoanType.GROUP, CollectionPermissions.COLLECTION_RECORD, centre.getBranchId());
        }

        return new CentreCollectionSheetResponse(
            today,
            centre.getId(),
            centre.getCentreNumber(),
            centre.getName(),
            centre.getBranchId(),
            branchName,
            centre.getMeetingDay(),
            centre.getMeetingTime(),
            centre.getMeetingPlace(),
            centre.getStatus(),
            agentId,
            agentName,
            activeMembers.size(),
            totals.todayEmiDue(),
            totals.overdueEarlierDue(),
            totals.penaltyDue(),
            totals.chargesDue(),
            totals.totalDue(),
            totals.collectedToday(),
            Money.scale(cashByMe),
            totals.openLoanCount(),
            totals.loansDueCount(),
            totals.loansCollectedTodayCount(),
            totals.loansPendingCount(),
            paymentModes,
            collectors,
            sheetRows
        );
    }

    @Transactional
    public CentreCollectionSubmitResponse collect(Long centreId, CentreCollectionRequest req) {
        CurrentUser user = CurrentUsers.require();
        if (user.loanType() != LoanType.GROUP) {
            throw new ForbiddenException("Active GROUP workspace is required");
        }
        ScopeFilter recordScope = PostingSupport.resolveScope(user, CollectionPermissions.COLLECTION_RECORD);
        LocalDate today = AppTime.today(clock);
        LocalDate scopeCheckDate = req.receiptDate() != null ? req.receiptDate() : today;
        Centre centre = loadAuthorizedCentre(centreId, recordScope, scopeCheckDate);

        validateNoDuplicates(req.items());

        List<Long> requestedLoanIds = req.items().stream().map(CentreCollectionItemRequest::loanId).toList();
        Map<Long, LoanCentreRef> refsByLoanId = loadLoanCentreRefs(requestedLoanIds);
        for (CentreCollectionItemRequest item : req.items()) {
            LoanCentreRef ref = refsByLoanId.get(item.loanId());
            if (ref == null || !Objects.equals(ref.centreId(), centreId)) {
                throw CentreCollectionRowException.forRow(
                    HttpStatus.BAD_REQUEST,
                    "LOAN_NOT_IN_CENTRE",
                    "Loan does not belong to the selected centre",
                    item.loanId(),
                    ref != null ? ref.loanNumber() : null);
            }
        }

        Long effectiveCollector = (req.collectedBy() != null && !Objects.equals(req.collectedBy(), user.userId()))
            ? req.collectedBy()
            : null;

        // Acquire row locks inside PostingService in ascending loanId order to prevent cross-request deadlocks.
        List<CentreCollectionItemRequest> sortedItems = req.items().stream()
            .sorted(Comparator.comparing(CentreCollectionItemRequest::loanId))
            .toList();

        Map<Long, ReceiptResponse> receiptsByLoanId = new HashMap<>(sortedItems.size());
        for (CentreCollectionItemRequest item : sortedItems) {
            ReceiptCommand cmd = new ReceiptCommand(
                item.loanId(),
                item.requestId(),
                item.amount(),
                item.mode(),
                item.reference(),
                Boolean.TRUE.equals(item.emiOnly()),
                req.receiptDate(),
                req.reason(),
                effectiveCollector,
                req.latitude(),
                req.longitude());
            try {
                ReceiptResponse posted = postingService.postReceipt(cmd, user);
                receiptsByLoanId.put(item.loanId(), posted);
            } catch (ApiException ex) {
                LoanCentreRef ref = refsByLoanId.get(item.loanId());
                throw CentreCollectionRowException.wrap(
                    ex, item.loanId(), ref != null ? ref.loanNumber() : null);
            }
        }

        List<ReceiptResponse> orderedReceipts = new ArrayList<>(req.items().size());
        BigDecimal totalCollected = Money.scale(BigDecimal.ZERO);
        boolean allReplayed = true;
        for (CentreCollectionItemRequest item : req.items()) {
            ReceiptResponse receipt = receiptsByLoanId.get(item.loanId());
            orderedReceipts.add(receipt);
            totalCollected = Money.scale(totalCollected.add(Money.scale(receipt.amount())));
            if (!receipt.replayed()) {
                allReplayed = false;
            }
        }

        return new CentreCollectionSubmitResponse(
            centre.getId(),
            centre.getCentreNumber(),
            centre.getName(),
            orderedReceipts.getFirst().receiptDate(),
            orderedReceipts.size(),
            totalCollected,
            allReplayed,
            List.copyOf(orderedReceipts)
        );
    }

    static Set<String> resolveMeetingDayCodes(String rawMeetingDay, LocalDate today) {
        if (rawMeetingDay == null || rawMeetingDay.isBlank()) {
            return null;
        }
        String token = rawMeetingDay.trim().toUpperCase(Locale.ROOT);
        if ("ALL".equals(token)) {
            return null;
        }
        if ("TODAY".equals(token)) {
            return Set.of(toMeetingDay(today.getDayOfWeek()).name(), MeetingDay.DAILY.name());
        }
        try {
            return Set.of(MeetingDay.valueOf(token).name());
        } catch (IllegalArgumentException ex) {
            throw new RuleViolationException("INVALID_FILTER", "Unknown meeting day: " + rawMeetingDay.trim());
        }
    }

    static void validateNoDuplicates(List<CentreCollectionItemRequest> items) {
        Set<Long> seenLoans = new HashSet<>();
        Set<String> seenRequests = new HashSet<>();
        List<FieldValidationError> errors = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            CentreCollectionItemRequest item = items.get(i);
            if (!seenLoans.add(item.loanId())) {
                errors.add(new FieldValidationError(
                    "items[" + i + "].loanId", "DUPLICATE_LOAN", "Duplicate loan in collection sheet"));
            }
            if (!seenRequests.add(item.requestId())) {
                errors.add(new FieldValidationError(
                    "items[" + i + "].requestId", "DUPLICATE_REQUEST_ID", "Duplicate requestId in collection sheet"));
            }
        }
        if (!errors.isEmpty()) {
            throw new FieldValidationException(errors);
        }
    }

    private Centre loadAuthorizedCentre(Long centreId, ScopeFilter scope, LocalDate ownOnDate) {
        Centre centre = centreRepository.findById(centreId)
            .orElseThrow(() -> NotFoundException.withCode(CENTRE_NOT_FOUND_CODE, CENTRE_NOT_FOUND_MSG));
        if (scope.isAll()) {
            return centre;
        }
        if (scope.isBranch()) {
            if (!scope.allowsBranch(centre.getBranchId())) {
                throw NotFoundException.withCode(CENTRE_NOT_FOUND_CODE, CENTRE_NOT_FOUND_MSG);
            }
            return centre;
        }
        boolean held = ownOnDate == null
            ? holdsCentreCurrently(centreId, scope.userId())
            : holdsCentreOn(centreId, scope.userId(), ownOnDate);
        if (!held) {
            throw NotFoundException.withCode(CENTRE_NOT_FOUND_CODE, CENTRE_NOT_FOUND_MSG);
        }
        return centre;
    }

    private boolean holdsCentreCurrently(Long centreId, Long userId) {
        return centreAgentRepository.findByCentreIdAndEndDateIsNull(centreId)
            .map(ca -> Objects.equals(ca.getAgentUserId(), userId))
            .orElse(false);
    }

    private boolean holdsCentreOn(Long centreId, Long userId, LocalDate onDate) {
        @SuppressWarnings("unchecked")
        List<Number> rows = entityManager.createNativeQuery("""
            SELECT ca.agent_user_id
              FROM sn_group.centre_agent ca
             WHERE ca.centre_id = :centreId
               AND ca.start_date <= :onDate
               AND (ca.end_date IS NULL OR ca.end_date >= :onDate)
             ORDER BY (CASE WHEN ca.end_date IS NULL THEN 0 ELSE 1 END) ASC,
                      ca.start_date DESC,
                      ca.id DESC
            """)
            .setParameter("centreId", centreId)
            .setParameter("onDate", onDate)
            .setMaxResults(1)
            .getResultList();
        return !rows.isEmpty() && Objects.equals(rows.getFirst().longValue(), userId);
    }

    private Page<Long> queryCentreIds(
        ScopeFilter scope,
        Long branchId,
        Set<String> meetingDayCodes,
        String normalizedQ,
        boolean includeInactive,
        int page,
        int size
    ) {
        StringBuilder where = new StringBuilder(" WHERE 1=1 ");
        if (scope.isBranch()) {
            where.append(" AND c.branch_id IN (:scopeBranches) ");
        } else if (scope.isOwn()) {
            where.append(" AND EXISTS (SELECT 1 FROM sn_group.centre_agent ca "
                + "WHERE ca.centre_id = c.id AND ca.end_date IS NULL AND ca.agent_user_id = :ownUserId) ");
        }
        if (branchId != null) {
            where.append(" AND c.branch_id = :branchId ");
        }
        if (meetingDayCodes != null) {
            where.append(" AND c.meeting_day IN (:meetingDays) ");
        }
        if (normalizedQ != null) {
            where.append(" AND (LOWER(c.name) LIKE :qPattern ESCAPE '!' "
                + "OR LOWER(c.centre_number) LIKE :qPattern ESCAPE '!') ");
        }
        if (includeInactive) {
            where.append(" AND c.status IN ('ACTIVE', 'INACTIVE') ");
        } else {
            where.append(" AND (c.status = 'ACTIVE' OR (c.status = 'INACTIVE' AND EXISTS ("
                + "SELECT 1 FROM sn_group.member_loan_application app "
                + "JOIN sn_group.loan_account la ON la.application_id = app.id "
                + "WHERE app.centre_id = c.id AND la.status IN ('ACTIVE', 'OVERDUE', 'NPA')))) ");
        }

        Query countQ = entityManager.createNativeQuery("SELECT COUNT(*) FROM sn_group.centre c " + where);
        Query dataQ = entityManager.createNativeQuery(
            "SELECT c.id FROM sn_group.centre c " + where + " ORDER BY c.name ASC, c.id ASC");

        bindListParams(countQ, scope, branchId, meetingDayCodes, normalizedQ);
        bindListParams(dataQ, scope, branchId, meetingDayCodes, normalizedQ);

        long total = ((Number) countQ.getSingleResult()).longValue();
        PageRequest pageable = PageRequest.of(page, size);
        if (total == 0) {
            return Page.empty(pageable);
        }

        dataQ.setFirstResult(page * size);
        dataQ.setMaxResults(size);
        @SuppressWarnings("unchecked")
        List<Number> rawIds = dataQ.getResultList();
        List<Long> ids = rawIds.stream().map(Number::longValue).toList();
        return new PageImpl<>(ids, pageable, total);
    }

    private static void bindListParams(
        Query q,
        ScopeFilter scope,
        Long branchId,
        Set<String> meetingDayCodes,
        String normalizedQ
    ) {
        if (scope.isBranch()) {
            q.setParameter("scopeBranches", scope.branchIds());
        } else if (scope.isOwn()) {
            q.setParameter("ownUserId", scope.userId());
        }
        if (branchId != null) {
            q.setParameter("branchId", branchId);
        }
        if (meetingDayCodes != null) {
            q.setParameter("meetingDays", meetingDayCodes);
        }
        if (normalizedQ != null) {
            q.setParameter("qPattern", CollectionFilterSupport.likeContainsPattern(normalizedQ));
        }
    }

    private Map<Long, List<DueLoanRow>> loadDueRowsByCentre(Collection<Long> centreIds, LocalDate today) {
        if (centreIds.isEmpty()) {
            return Map.of();
        }
        List<Long> distinctCentres = centreIds.stream().distinct().toList();
        Map<Long, Long> centreByLoan = new LinkedHashMap<>();
        for (int start = 0; start < distinctCentres.size(); start += CHUNK_SIZE) {
            List<Long> chunk = distinctCentres.subList(start, Math.min(distinctCentres.size(), start + CHUNK_SIZE));
            @SuppressWarnings("unchecked")
            List<Object[]> pairs = entityManager.createNativeQuery("""
                SELECT DISTINCT app.centre_id, la.id
                  FROM sn_group.loan_account la
                  JOIN sn_group.member_loan_application app ON app.id = la.application_id
                 WHERE app.centre_id IN :centreIds
                   AND (
                         la.status IN ('ACTIVE', 'OVERDUE', 'NPA')
                      OR (
                           la.status IN ('CLOSED', 'FORECLOSED')
                       AND EXISTS (
                             SELECT 1
                               FROM sn_group.loan_receipt r
                              WHERE r.loan_id = la.id
                                AND r.status = 'POSTED'
                                AND r.reverses_receipt_id IS NULL
                                AND r.receipt_date = :today
                           )
                         )
                       )
                """)
                .setParameter("centreIds", chunk)
                .setParameter("today", today)
                .getResultList();
            for (Object[] pair : pairs) {
                centreByLoan.put(((Number) pair[1]).longValue(), ((Number) pair[0]).longValue());
            }
        }
        if (centreByLoan.isEmpty()) {
            return Map.of();
        }

        List<Long> loanIds = new ArrayList<>(centreByLoan.keySet());
        List<GroupLoanAccount> accounts = new ArrayList<>(loanIds.size());
        for (int start = 0; start < loanIds.size(); start += CHUNK_SIZE) {
            List<Long> chunk = loanIds.subList(start, Math.min(loanIds.size(), start + CHUNK_SIZE));
            accounts.addAll(groupLoanAccountRepository.findAllById(chunk));
        }

        List<DueLoanRow> evaluated = collectionQueryService.dueRowsForLoans(LoanType.GROUP, accounts, today);
        Map<Long, List<DueLoanRow>> grouped = new LinkedHashMap<>();
        for (DueLoanRow row : evaluated) {
            Long cId = centreByLoan.get(row.loanId());
            if (cId != null) {
                grouped.computeIfAbsent(cId, ignored -> new ArrayList<>()).add(row);
            }
        }
        return grouped;
    }

    private Map<Long, LoanCentreRef> loadLoanCentreRefs(Collection<Long> loanIds) {
        List<Long> distinct = new ArrayList<>(new LinkedHashSet<>(loanIds));
        Map<Long, LoanCentreRef> refs = new HashMap<>(distinct.size());
        for (int start = 0; start < distinct.size(); start += CHUNK_SIZE) {
            List<Long> chunk = distinct.subList(start, Math.min(distinct.size(), start + CHUNK_SIZE));
            @SuppressWarnings("unchecked")
            List<Object[]> rows = entityManager.createNativeQuery("""
                SELECT la.id, la.loan_number, app.centre_id
                  FROM sn_group.loan_account la
                  LEFT JOIN sn_group.member_loan_application app ON app.id = la.application_id
                 WHERE la.id IN :loanIds
                """)
                .setParameter("loanIds", chunk)
                .getResultList();
            for (Object[] row : rows) {
                Long id = ((Number) row[0]).longValue();
                String loanNumber = (String) row[1];
                Long cId = row[2] != null ? ((Number) row[2]).longValue() : null;
                refs.put(id, new LoanCentreRef(loanNumber, cId));
            }
        }
        return refs;
    }

    private static CentreCollectionLoanRow toSheetRow(DueLoanRow row, boolean leader) {
        return new CentreCollectionLoanRow(
            row.loanId(),
            row.loanNumber(),
            row.borrowerId(),
            row.borrowerName(),
            row.borrowerPhone(),
            leader,
            row.loanStatus(),
            row.instalmentAmount(),
            row.todayEmiDue(),
            row.overdueEarlierDue(),
            row.instalmentDue(),
            row.instalmentOutstanding(),
            row.penaltyDue(),
            row.bounceDue(),
            row.feeDue(),
            row.chargesDue(),
            row.totalDue(),
            row.maxCollectible(),
            row.overdueInstalments(),
            row.nextDueDate(),
            row.paidToday(),
            row.collectionStatus(),
            row.pastTenure()
        );
    }

    private static MeetingDay toMeetingDay(DayOfWeek dow) {
        return switch (dow) {
            case MONDAY -> MeetingDay.MON;
            case TUESDAY -> MeetingDay.TUE;
            case WEDNESDAY -> MeetingDay.WED;
            case THURSDAY -> MeetingDay.THU;
            case FRIDAY -> MeetingDay.FRI;
            case SATURDAY -> MeetingDay.SAT;
            case SUNDAY -> MeetingDay.SUN;
        };
    }

    private record LoanCentreRef(String loanNumber, Long centreId) {
    }

    private record CentreTotals(
        BigDecimal todayEmiDue,
        BigDecimal overdueEarlierDue,
        BigDecimal penaltyDue,
        BigDecimal chargesDue,
        BigDecimal totalDue,
        BigDecimal collectedToday,
        int openLoanCount,
        long loansDueCount,
        long loansCollectedTodayCount,
        long loansPendingCount
    ) {
        static CentreTotals fromRows(List<DueLoanRow> rows) {
            BigDecimal zero = Money.scale(BigDecimal.ZERO);
            BigDecimal todayEmi = zero;
            BigDecimal overdueEarlier = zero;
            BigDecimal penalty = zero;
            BigDecimal charges = zero;
            BigDecimal total = zero;
            BigDecimal collected = zero;
            int openCount = 0;
            long dueCount = 0;
            long collectedCount = 0;
            long pendingCount = 0;

            for (DueLoanRow row : rows) {
                if (OPEN_STATUSES.contains(row.loanStatus())) {
                    openCount++;
                }
                todayEmi = Money.scale(todayEmi.add(row.todayEmiDue()));
                overdueEarlier = Money.scale(overdueEarlier.add(row.overdueEarlierDue()));
                penalty = Money.scale(penalty.add(row.penaltyDue()));
                charges = Money.scale(charges.add(row.chargesDue()));
                total = Money.scale(total.add(row.totalDue()));
                collected = Money.scale(collected.add(row.paidToday()));

                boolean hasDue = row.totalDue().compareTo(BigDecimal.ZERO) > 0;
                boolean hasPaid = row.paidToday().compareTo(BigDecimal.ZERO) > 0;
                if (hasDue || hasPaid) {
                    dueCount++;
                }
                if (hasPaid) {
                    collectedCount++;
                }
                if (hasDue) {
                    pendingCount++;
                }
            }
            return new CentreTotals(
                todayEmi, overdueEarlier, penalty, charges, total, collected,
                openCount, dueCount, collectedCount, pendingCount);
        }
    }
}
