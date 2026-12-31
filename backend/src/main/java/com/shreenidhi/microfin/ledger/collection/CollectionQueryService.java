package com.shreenidhi.microfin.ledger.collection;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ForbiddenException;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.common.money.Money;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.ScopeFilter;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.identity.StaffReadService;
import com.shreenidhi.microfin.core.masters.BranchReadService;
import com.shreenidhi.microfin.core.settings.LookupService;
import com.shreenidhi.microfin.ledger.LedgerRepositories;
import com.shreenidhi.microfin.ledger.LedgerRepositorySet;
import com.shreenidhi.microfin.ledger.LoanScopeGuard;
import com.shreenidhi.microfin.ledger.collection.CollectionFilterSupport.DateWindow;
import com.shreenidhi.microfin.ledger.collection.CollectionFilterSupport.DuesSort;
import com.shreenidhi.microfin.ledger.collection.CollectionFilterSupport.StatusFilter;
import com.shreenidhi.microfin.ledger.collection.api.CollectionHistoryRow;
import com.shreenidhi.microfin.ledger.collection.api.CollectionSummaryDto;
import com.shreenidhi.microfin.ledger.collection.api.CollectorOption;
import com.shreenidhi.microfin.ledger.collection.api.DueLoanRow;
import com.shreenidhi.microfin.ledger.collection.api.DueLoanStatus;
import com.shreenidhi.microfin.ledger.domain.ChargeType;
import com.shreenidhi.microfin.ledger.domain.LoanAccountBase;
import com.shreenidhi.microfin.ledger.domain.LoanAccountRepository;
import com.shreenidhi.microfin.ledger.domain.LoanAllocationBase;
import com.shreenidhi.microfin.ledger.domain.LoanInstallmentRepository.LoanInstallmentAggregate;
import com.shreenidhi.microfin.ledger.domain.LoanReceiptBase;
import com.shreenidhi.microfin.ledger.domain.LoanReceiptRepository;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.domain.PaymentMode;
import com.shreenidhi.microfin.ledger.domain.ReceiptStatus;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccount;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanReceipt;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanAccount;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanReceipt;
import com.shreenidhi.microfin.ledger.handover.CashInHand;
import com.shreenidhi.microfin.ledger.posting.BorrowerNamePort;
import com.shreenidhi.microfin.ledger.posting.BorrowerNamePort.BorrowerSummary;
import com.shreenidhi.microfin.ledger.posting.ChargeBalance;
import com.shreenidhi.microfin.ledger.posting.CollectionPermissions;
import com.shreenidhi.microfin.ledger.posting.LoanOwnership;
import com.shreenidhi.microfin.ledger.posting.LoanOwnership.HeldPeriod;
import com.shreenidhi.microfin.ledger.posting.LoanOwnership.LoanHolder;
import com.shreenidhi.microfin.ledger.posting.PostingSupport;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Scoped query service for the Collection screen (/summary, /dues, /history, /filters/collectors) (T-20). */
@Service
@RequiredArgsConstructor
public class CollectionQueryService {

    private static final int CHUNK_SIZE = 500;
    private static final Set<LoanStatus> OPEN_STATUSES = Set.of(
        LoanStatus.ACTIVE, LoanStatus.OVERDUE, LoanStatus.NPA);
    private static final Set<LoanStatus> CLOSED_TODAY_STATUSES = Set.of(
        LoanStatus.CLOSED, LoanStatus.FORECLOSED);

    private final LedgerRepositories ledgerRepositories;
    private final LoanScopeGuard loanScopeGuard;
    private final LoanOwnership loanOwnership;
    private final BorrowerNamePort borrowerNamePort;
    private final BranchReadService branchReadService;
    private final StaffReadService staffReadService;
    private final CashInHand cashInHand;
    private final LookupService lookupService;
    private final Clock clock;

    @Transactional(readOnly = true)
    public CollectionSummaryDto summary(CurrentUser user, Long branchId, Long heldBy) {
        Objects.requireNonNull(user, "user must not be null");
        LoanType loanType = requireWorkspace(user);
        ScopeFilter scope = loanScopeGuard.resolveScope(user, CollectionPermissions.COLLECTION_VIEW);
        LocalDate today = AppTime.today(clock);

        ResolvedHoldScope holdScope = resolveHoldScope(scope, loanType, branchId, heldBy, "heldBy", today);
        BigDecimal cashCollected = cashInHand.onDate(loanType, user.userId(), today);
        if (holdScope.emptyScope()) {
            return zeroSummary(today, cashCollected);
        }

        LedgerRepositorySet repos = ledgerRepositories.forType(loanType);
        List<? extends LoanAccountBase> candidates = findAllCandidates(
            repos.accounts(), loanType, scope, branchId, holdScope.heldLoanIds(), null, Set.of(), today);
        if (candidates.isEmpty()) {
            return zeroSummary(today, cashCollected);
        }

        EvaluationContext eval = evaluateLoans(repos, candidates, today, true);
        return buildSummary(eval, today, cashCollected);
    }

    @Transactional(readOnly = true)
    public Page<DueLoanRow> dues(
        CurrentUser user,
        Long branchId,
        Long heldBy,
        List<String> rawStatuses,
        String rawQ,
        int page,
        int size,
        String rawSort
    ) {
        Objects.requireNonNull(user, "user must not be null");
        LoanType loanType = requireWorkspace(user);
        ScopeFilter scope = loanScopeGuard.resolveScope(user, CollectionPermissions.COLLECTION_VIEW);
        LocalDate today = AppTime.today(clock);

        StatusFilter statusFilter = CollectionFilterSupport.parseStatuses(rawStatuses);
        DuesSort sort = CollectionFilterSupport.parseDuesSort(rawSort);
        String q = CollectionFilterSupport.validateSearchQuery(rawQ);
        CollectionFilterSupport.validatePageParams(page, size);

        ResolvedHoldScope holdScope = resolveHoldScope(scope, loanType, branchId, heldBy, "heldBy", today);
        if (holdScope.emptyScope()) {
            return Page.empty(PageRequest.of(page, size));
        }

        LedgerRepositorySet repos = ledgerRepositories.forType(loanType);
        Set<Long> matchedBorrowers = q != null ? borrowerNamePort.matchingIds(loanType, q) : Set.of();

        // Fast path (§8.2): status=ALL + sort=loanNumber,asc pages in SQL first
        if (statusFilter.allSelected() && sort == DuesSort.LOAN_NUMBER_ASC) {
            return duesFastPath(
                repos, loanType, scope, branchId, holdScope.heldLoanIds(), q, matchedBorrowers, page, size, today);
        }

        List<? extends LoanAccountBase> candidates = findAllCandidates(
            repos.accounts(), loanType, scope, branchId, holdScope.heldLoanIds(), q, matchedBorrowers, today);
        if (candidates.isEmpty()) {
            return Page.empty(PageRequest.of(page, size));
        }

        EvaluationContext eval = evaluateLoans(repos, candidates, today, false);
        List<EvaluatedLoan> filtered = eval.loans().stream()
            .filter(item -> statusFilter.statuses().contains(item.collectionStatus()))
            .sorted(duesComparator(sort))
            .toList();

        int fromIdx = page * size;
        if (fromIdx >= filtered.size()) {
            return new PageImpl<>(List.of(), PageRequest.of(page, size), filtered.size());
        }
        int toIdx = Math.min(fromIdx + size, filtered.size());
        List<DueLoanRow> rows = hydrateDueRows(loanType, filtered.subList(fromIdx, toIdx), today);
        return new PageImpl<>(rows, PageRequest.of(page, size), filtered.size());
    }

    @Transactional(readOnly = true)
    public Page<CollectionHistoryRow> history(
        CurrentUser user,
        LocalDate from,
        LocalDate to,
        Long branchId,
        Long collectedBy,
        String rawMode,
        Boolean includeReversed,
        String rawQ,
        int page,
        int size
    ) {
        Objects.requireNonNull(user, "user must not be null");
        LoanType loanType = requireWorkspace(user);
        ScopeFilter scope = loanScopeGuard.resolveScope(user, CollectionPermissions.COLLECTION_VIEW);
        LocalDate today = AppTime.today(clock);

        DateWindow dates = CollectionFilterSupport.validateHistoryDates(from, to, today);
        PaymentMode mode = CollectionFilterSupport.parsePaymentMode(rawMode);
        String q = CollectionFilterSupport.validateSearchQuery(rawQ);
        CollectionFilterSupport.validatePageParams(page, size);
        boolean includeRev = includeReversed == null || includeReversed;

        if (scope.isOwn()) {
            if (collectedBy != null && !collectedBy.equals(user.userId())) {
                throw new ForbiddenException(
                    "SCOPE_NOT_ALLOWED", "OWN scope permits viewing only your own collection history");
            }
        } else if (scope.isBranch()) {
            if (branchId != null) {
                scope.assertBranch(branchId);
            }
            if (scope.branchIds().isEmpty()) {
                return Page.empty(PageRequest.of(page, size));
            }
        }

        List<HeldPeriod> heldPeriods = scope.isOwn()
            ? loanOwnership.heldPeriods(loanType, user.userId(), dates.from(), dates.to())
            : List.of();
        Set<Long> matchedBorrowers = q != null ? borrowerNamePort.matchingIds(loanType, q) : Set.of();

        LedgerRepositorySet repos = ledgerRepositories.forType(loanType);
        Pageable pageable = PageRequest.of(
            page, size, Sort.by(Sort.Order.desc("receiptDate"), Sort.Order.desc("id")));
        Specification<LoanReceiptBase> spec = buildHistorySpec(
            loanType, scope, user.userId(), heldPeriods, dates, branchId, collectedBy,
            mode, includeRev, q, matchedBorrowers);

        Page<? extends LoanReceiptBase> receiptPage = findHistoryPage(repos.receipts(), spec, pageable);
        if (receiptPage.isEmpty()) {
            return Page.empty(pageable);
        }

        List<CollectionHistoryRow> rows = hydrateHistoryRows(loanType, repos, receiptPage.getContent());
        return new PageImpl<>(rows, pageable, receiptPage.getTotalElements());
    }

    @Transactional(readOnly = true)
    public List<CollectorOption> collectors(CurrentUser user, Long branchId) {
        Objects.requireNonNull(user, "user must not be null");
        LoanType loanType = requireWorkspace(user);
        ScopeFilter scope = loanScopeGuard.resolveScope(user, CollectionPermissions.COLLECTION_VIEW);
        if (branchId == null) {
            throw new RuleViolationException("INVALID_FILTER", "branchId is required");
        }
        if (scope.isOwn()) {
            return List.of();
        }
        if (scope.isBranch()) {
            scope.assertBranch(branchId);
        }
        return staffReadService.activeHoldersInBranch(loanType, CollectionPermissions.COLLECTION_RECORD, branchId)
            .stream()
            .map(staff -> new CollectorOption(staff.id(), staff.displayName()))
            .toList();
    }

    static DueLoanStatus deriveCollectionStatus(
        BigDecimal paidToday,
        BigDecimal totalDue,
        BigDecimal overdueEarlierDue,
        BigDecimal penaltyDue,
        BigDecimal bounceDue,
        boolean hasFuturePaid
    ) {
        if (paidToday.compareTo(BigDecimal.ZERO) > 0) {
            return totalDue.compareTo(BigDecimal.ZERO) == 0
                ? DueLoanStatus.PAID_TODAY
                : DueLoanStatus.PARTIAL;
        }
        if (overdueEarlierDue.compareTo(BigDecimal.ZERO) > 0
            || penaltyDue.add(bounceDue).compareTo(BigDecimal.ZERO) > 0) {
            return DueLoanStatus.OVERDUE;
        }
        if (totalDue.compareTo(BigDecimal.ZERO) > 0) {
            return DueLoanStatus.DUE;
        }
        return hasFuturePaid ? DueLoanStatus.ADVANCE : DueLoanStatus.NOT_DUE;
    }

    private Page<DueLoanRow> duesFastPath(
        LedgerRepositorySet repos,
        LoanType loanType,
        ScopeFilter scope,
        Long branchId,
        Set<Long> heldLoanIds,
        String q,
        Set<Long> matchedBorrowers,
        int page,
        int size,
        LocalDate today
    ) {
        Pageable pageable = PageRequest.of(page, size, Sort.by(Sort.Order.asc("loanNumber")));
        Page<? extends LoanAccountBase> accountPage = findPagedCandidates(
            repos.accounts(), loanType, scope, branchId, heldLoanIds, q, matchedBorrowers, today, pageable);
        if (accountPage.isEmpty()) {
            return Page.empty(pageable);
        }
        EvaluationContext eval = evaluateLoans(repos, accountPage.getContent(), today, false);
        List<DueLoanRow> rows = hydrateDueRows(loanType, eval.loans(), today);
        return new PageImpl<>(rows, pageable, accountPage.getTotalElements());
    }

    private ResolvedHoldScope resolveHoldScope(
        ScopeFilter scope,
        LoanType loanType,
        Long branchId,
        Long filterUserId,
        String paramName,
        LocalDate today
    ) {
        if (scope.isOwn()) {
            if (filterUserId != null && !filterUserId.equals(scope.userId())) {
                throw new ForbiddenException(
                    "SCOPE_NOT_ALLOWED",
                    "OWN scope does not permit filtering by another user via " + paramName);
            }
            Set<Long> held = loanOwnership.heldLoanIds(loanType, scope.userId(), today);
            return new ResolvedHoldScope(held, held.isEmpty());
        }
        if (scope.isBranch()) {
            if (branchId != null) {
                scope.assertBranch(branchId);
            }
            if (scope.branchIds().isEmpty()) {
                return new ResolvedHoldScope(null, true);
            }
        }
        if (filterUserId != null) {
            Set<Long> held = loanOwnership.heldLoanIds(loanType, filterUserId, today);
            return new ResolvedHoldScope(held, held.isEmpty());
        }
        return new ResolvedHoldScope(null, false);
    }

    @SuppressWarnings("unchecked")
    private List<? extends LoanAccountBase> findAllCandidates(
        LoanAccountRepository<? extends LoanAccountBase> repo,
        LoanType loanType,
        ScopeFilter scope,
        Long branchId,
        Set<Long> heldLoanIds,
        String q,
        Set<Long> matchedBorrowers,
        LocalDate today
    ) {
        Specification<LoanAccountBase> spec = buildCandidateSpec(
            loanType, scope, branchId, heldLoanIds, q, matchedBorrowers, today);
        return ((LoanAccountRepository<LoanAccountBase>) repo).findAll(spec);
    }

    @SuppressWarnings("unchecked")
    private Page<? extends LoanAccountBase> findPagedCandidates(
        LoanAccountRepository<? extends LoanAccountBase> repo,
        LoanType loanType,
        ScopeFilter scope,
        Long branchId,
        Set<Long> heldLoanIds,
        String q,
        Set<Long> matchedBorrowers,
        LocalDate today,
        Pageable pageable
    ) {
        Specification<LoanAccountBase> spec = buildCandidateSpec(
            loanType, scope, branchId, heldLoanIds, q, matchedBorrowers, today);
        return ((LoanAccountRepository<LoanAccountBase>) repo).findAll(spec, pageable);
    }

    @SuppressWarnings("unchecked")
    private Page<? extends LoanReceiptBase> findHistoryPage(
        LoanReceiptRepository<? extends LoanReceiptBase> repo,
        Specification<LoanReceiptBase> spec,
        Pageable pageable
    ) {
        return ((LoanReceiptRepository<LoanReceiptBase>) repo).findAll(spec, pageable);
    }

    private Specification<LoanAccountBase> buildCandidateSpec(
        LoanType loanType,
        ScopeFilter scope,
        Long branchId,
        Set<Long> heldLoanIds,
        String q,
        Set<Long> matchedBorrowers,
        LocalDate today
    ) {
        Class<? extends LoanReceiptBase> receiptEntity = receiptEntityClass(loanType);
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();

            // Rule 4: open statuses OR (CLOSED/FORECLOSED with POSTED receipt today)
            Subquery<Long> todayReceiptSub = query.subquery(Long.class);
            Root<? extends LoanReceiptBase> recRoot = todayReceiptSub.from(receiptEntity);
            todayReceiptSub.select(cb.literal(1L)).where(
                cb.equal(recRoot.get("loanId"), root.get("id")),
                cb.equal(recRoot.get("status"), ReceiptStatus.POSTED),
                cb.equal(recRoot.get("receiptDate"), today));
            predicates.add(cb.or(
                root.get("status").in(OPEN_STATUSES),
                cb.and(root.get("status").in(CLOSED_TODAY_STATUSES), cb.exists(todayReceiptSub))));

            if (scope.isBranch()) {
                Set<Long> branches = branchId != null ? Set.of(branchId) : scope.branchIds();
                predicates.add(root.get("branchId").in(branches));
            } else if (branchId != null) {
                predicates.add(cb.equal(root.get("branchId"), branchId));
            }

            if (heldLoanIds != null) {
                predicates.add(root.get("id").in(heldLoanIds));
            }

            if (q != null) {
                Predicate loanNoLike = cb.like(
                    cb.lower(root.get("loanNumber")),
                    CollectionFilterSupport.likeContainsPattern(q),
                    '!');
                if (matchedBorrowers.isEmpty()) {
                    predicates.add(loanNoLike);
                } else {
                    predicates.add(cb.or(loanNoLike, root.get("borrowerId").in(matchedBorrowers)));
                }
            }

            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }

    private Specification<LoanReceiptBase> buildHistorySpec(
        LoanType loanType,
        ScopeFilter scope,
        Long callerId,
        List<HeldPeriod> heldPeriods,
        DateWindow dates,
        Long branchId,
        Long collectedBy,
        PaymentMode mode,
        boolean includeReversed,
        String q,
        Set<Long> matchedBorrowers
    ) {
        Class<? extends LoanAccountBase> accountEntity = accountEntityClass(loanType);
        Class<? extends LoanReceiptBase> receiptEntity = receiptEntityClass(loanType);
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("status"), ReceiptStatus.POSTED));
            predicates.add(cb.between(root.get("receiptDate"), dates.from(), dates.to()));

            if (scope.isOwn()) {
                Predicate ownCollector = cb.equal(root.get("collectedBy"), callerId);
                if (heldPeriods.isEmpty()) {
                    predicates.add(ownCollector);
                } else {
                    List<Predicate> ownClauses = new ArrayList<>(heldPeriods.size() + 1);
                    ownClauses.add(ownCollector);
                    for (HeldPeriod hp : heldPeriods) {
                        ownClauses.add(cb.and(
                            cb.equal(root.get("loanId"), hp.loanId()),
                            cb.between(root.get("receiptDate"), hp.from(), hp.to())));
                    }
                    predicates.add(cb.or(ownClauses.toArray(Predicate[]::new)));
                }
                if (branchId != null) {
                    predicates.add(loanSubqueryMatchesBranch(query, cb, root, accountEntity, Set.of(branchId)));
                }
            } else if (scope.isBranch()) {
                Set<Long> branches = branchId != null ? Set.of(branchId) : scope.branchIds();
                predicates.add(loanSubqueryMatchesBranch(query, cb, root, accountEntity, branches));
            } else if (branchId != null) {
                predicates.add(loanSubqueryMatchesBranch(query, cb, root, accountEntity, Set.of(branchId)));
            }

            if (collectedBy != null) {
                predicates.add(cb.equal(root.get("collectedBy"), collectedBy));
            }
            if (mode != null) {
                predicates.add(cb.equal(root.get("mode"), mode));
            }
            if (!includeReversed) {
                predicates.add(cb.isNull(root.get("reversesReceiptId")));
                Subquery<Long> revSub = query.subquery(Long.class);
                Root<? extends LoanReceiptBase> revRoot = revSub.from(receiptEntity);
                revSub.select(cb.literal(1L))
                    .where(cb.equal(revRoot.get("reversesReceiptId"), root.get("id")));
                predicates.add(cb.not(cb.exists(revSub)));
            }
            if (q != null) {
                String pattern = CollectionFilterSupport.likeContainsPattern(q);
                Predicate receiptLike = cb.like(cb.lower(root.get("receiptNumber")), pattern, '!');
                Subquery<Long> loanSub = query.subquery(Long.class);
                Root<? extends LoanAccountBase> loanRoot = loanSub.from(accountEntity);
                Predicate loanNoLike = cb.like(cb.lower(loanRoot.get("loanNumber")), pattern, '!');
                Predicate loanMatch = matchedBorrowers.isEmpty()
                    ? loanNoLike
                    : cb.or(loanNoLike, loanRoot.get("borrowerId").in(matchedBorrowers));
                loanSub.select(cb.literal(1L)).where(
                    cb.equal(loanRoot.get("id"), root.get("loanId")),
                    loanMatch);
                predicates.add(cb.or(receiptLike, cb.exists(loanSub)));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }

    private static Predicate loanSubqueryMatchesBranch(
        jakarta.persistence.criteria.CriteriaQuery<?> query,
        jakarta.persistence.criteria.CriteriaBuilder cb,
        Root<LoanReceiptBase> root,
        Class<? extends LoanAccountBase> accountEntity,
        Set<Long> branchIds
    ) {
        Subquery<Long> sub = query.subquery(Long.class);
        Root<? extends LoanAccountBase> loanRoot = sub.from(accountEntity);
        Predicate branchPred = branchIds.size() == 1
            ? cb.equal(loanRoot.get("branchId"), branchIds.iterator().next())
            : loanRoot.get("branchId").in(branchIds);
        sub.select(cb.literal(1L)).where(cb.equal(loanRoot.get("id"), root.get("loanId")), branchPred);
        return cb.exists(sub);
    }

    @Transactional(readOnly = true)
    public List<DueLoanRow> dueRowsForLoans(
        LoanType loanType,
        List<? extends LoanAccountBase> loans,
        LocalDate today
    ) {
        Objects.requireNonNull(loanType, "loanType must not be null");
        Objects.requireNonNull(today, "today must not be null");
        if (loans == null || loans.isEmpty()) {
            return List.of();
        }
        LedgerRepositorySet repos = ledgerRepositories.forType(loanType);
        EvaluationContext eval = evaluateLoans(repos, loans, today, false);
        return hydrateDueRows(loanType, eval.loans(), today);
    }

    private EvaluationContext evaluateLoans(
        LedgerRepositorySet repos,
        List<? extends LoanAccountBase> loans,
        LocalDate today,
        boolean computeReversalSummary
    ) {
        List<Long> loanIds = loans.stream().map(LoanAccountBase::getId).toList();
        Map<Long, LoanInstallmentAggregate> aggByLoan = new HashMap<>();
        Map<Long, List<ChargeBalance>> openChargesByLoan = new HashMap<>();
        List<LoanReceiptBase> todayReceipts = new ArrayList<>();

        for (List<Long> chunk : partition(loanIds, CHUNK_SIZE)) {
            for (LoanInstallmentAggregate agg : repos.installments().aggregateDuesByLoanIdIn(chunk, today)) {
                aggByLoan.put(agg.getLoanId(), agg);
            }
            openChargesByLoan.putAll(PostingSupport.loadOpenChargesByLoan(repos, chunk));
            todayReceipts.addAll(
                repos.receipts().findByLoanIdInAndStatusAndReceiptDate(chunk, ReceiptStatus.POSTED, today));
        }

        Set<Long> reversedTodayIds = new HashSet<>();
        Set<Long> reversalTargets = new HashSet<>();
        for (LoanReceiptBase r : todayReceipts) {
            if (r.getReversesReceiptId() != null) {
                reversedTodayIds.add(r.getReversesReceiptId());
                if (computeReversalSummary) {
                    reversalTargets.add(r.getReversesReceiptId());
                }
            }
        }

        Map<Long, BigDecimal> paidTodayByLoan = new HashMap<>();
        for (LoanReceiptBase r : todayReceipts) {
            if (r.getReversesReceiptId() == null && !reversedTodayIds.contains(r.getId())) {
                paidTodayByLoan.merge(r.getLoanId(), Money.scale(r.getAmount()), BigDecimal::add);
            }
        }

        BigDecimal reversedTodayAmount = Money.scale(BigDecimal.ZERO);
        BigDecimal priorDayReversedTodayAmount = Money.scale(BigDecimal.ZERO);
        if (computeReversalSummary && !reversalTargets.isEmpty()) {
            Map<Long, LocalDate> originalDates = new HashMap<>();
            for (List<Long> chunk : partition(new ArrayList<>(reversalTargets), CHUNK_SIZE)) {
                for (LoanReceiptBase orig : repos.receipts().findAllByIdIn(chunk)) {
                    originalDates.put(orig.getId(), orig.getReceiptDate());
                }
            }
            for (LoanReceiptBase r : todayReceipts) {
                if (r.getReversesReceiptId() != null) {
                    BigDecimal revAmt = Money.scale(r.getAmount().abs());
                    reversedTodayAmount = Money.scale(reversedTodayAmount.add(revAmt));
                    LocalDate origDate = originalDates.get(r.getReversesReceiptId());
                    if (origDate != null && origDate.isBefore(today)) {
                        priorDayReversedTodayAmount = Money.scale(priorDayReversedTodayAmount.add(revAmt));
                    }
                }
            }
        }

        BigDecimal zero = Money.scale(BigDecimal.ZERO);
        List<EvaluatedLoan> evaluated = new ArrayList<>(loans.size());
        for (LoanAccountBase loan : loans) {
            evaluated.add(evaluateSingleLoan(
                loan,
                aggByLoan.get(loan.getId()),
                openChargesByLoan.getOrDefault(loan.getId(), List.of()),
                Money.scale(paidTodayByLoan.getOrDefault(loan.getId(), zero)),
                today));
        }
        return new EvaluationContext(evaluated, reversedTodayAmount, priorDayReversedTodayAmount);
    }

    private static EvaluatedLoan evaluateSingleLoan(
        LoanAccountBase loan,
        LoanInstallmentAggregate agg,
        List<ChargeBalance> charges,
        BigDecimal paidToday,
        LocalDate today
    ) {
        BigDecimal zero = Money.scale(BigDecimal.ZERO);
        boolean terminalZero = loan.getStatus() == LoanStatus.FORECLOSED
            || loan.getStatus() == LoanStatus.WRITTEN_OFF;

        BigDecimal todayEmiDue = zero;
        BigDecimal overdueEarlierDue = zero;
        BigDecimal instalmentOutstanding = zero;
        LocalDate nextDueDate = null;
        int overdueInstalments = 0;
        boolean hasFuturePaid = agg != null
            && agg.getHasFuturePaidFlag() != null
            && agg.getHasFuturePaidFlag() > 0;

        BigDecimal penaltyDue = zero;
        BigDecimal bounceDue = zero;
        BigDecimal feeDue = zero;

        if (!terminalZero) {
            if (agg != null) {
                todayEmiDue = agg.getTodayEmiDue() != null ? Money.scale(agg.getTodayEmiDue()) : zero;
                overdueEarlierDue = agg.getOverdueEarlierDue() != null ? Money.scale(agg.getOverdueEarlierDue()) : zero;
                instalmentOutstanding = agg.getInstalmentOutstanding() != null
                    ? Money.scale(agg.getInstalmentOutstanding()) : zero;
                nextDueDate = agg.getNextDueDate();
                overdueInstalments = agg.getOverdueInstalments() != null
                    ? agg.getOverdueInstalments().intValue() : 0;
            }
            for (ChargeBalance cb : charges) {
                BigDecimal bal = Money.scale(cb.balance());
                if (cb.chargeType() == ChargeType.PENALTY) {
                    penaltyDue = Money.scale(penaltyDue.add(bal));
                } else if (cb.chargeType() == ChargeType.BOUNCE) {
                    bounceDue = Money.scale(bounceDue.add(bal));
                } else if (cb.chargeType() == ChargeType.PROCESSING_FEE
                    || cb.chargeType() == ChargeType.OTHER_FEE) {
                    feeDue = Money.scale(feeDue.add(bal));
                }
            }
        }

        BigDecimal instalmentDue = Money.scale(todayEmiDue.add(overdueEarlierDue));
        BigDecimal chargesDue = Money.scale(penaltyDue.add(bounceDue).add(feeDue));
        BigDecimal totalDue = Money.scale(instalmentDue.add(chargesDue));
        BigDecimal maxCollectible = Money.scale(instalmentOutstanding.add(chargesDue));
        DueLoanStatus collectionStatus = deriveCollectionStatus(
            paidToday, totalDue, overdueEarlierDue, penaltyDue, bounceDue, hasFuturePaid);
        boolean pastTenure = loan.getEndDate() != null && today.isAfter(loan.getEndDate());

        return new EvaluatedLoan(
            loan,
            todayEmiDue,
            overdueEarlierDue,
            instalmentDue,
            instalmentOutstanding,
            penaltyDue,
            bounceDue,
            feeDue,
            chargesDue,
            totalDue,
            maxCollectible,
            overdueInstalments,
            nextDueDate,
            paidToday,
            collectionStatus,
            pastTenure);
    }

    private static CollectionSummaryDto buildSummary(
        EvaluationContext eval,
        LocalDate today,
        BigDecimal cashCollectedByMeToday
    ) {
        BigDecimal todayEmiDue = Money.scale(BigDecimal.ZERO);
        BigDecimal overdueEarlierDue = Money.scale(BigDecimal.ZERO);
        BigDecimal penaltyDue = Money.scale(BigDecimal.ZERO);
        BigDecimal totalDue = Money.scale(BigDecimal.ZERO);
        BigDecimal collectedToday = Money.scale(BigDecimal.ZERO);
        long loansDueCount = 0;
        long loansCollectedTodayCount = 0;
        long loansPendingCount = 0;

        for (EvaluatedLoan item : eval.loans()) {
            todayEmiDue = Money.scale(todayEmiDue.add(item.todayEmiDue()));
            overdueEarlierDue = Money.scale(overdueEarlierDue.add(item.overdueEarlierDue()));
            penaltyDue = Money.scale(penaltyDue.add(item.penaltyDue()));
            totalDue = Money.scale(totalDue.add(item.totalDue()));
            collectedToday = Money.scale(collectedToday.add(item.paidToday()));

            boolean hasDue = item.totalDue().compareTo(BigDecimal.ZERO) > 0;
            boolean hasPaid = item.paidToday().compareTo(BigDecimal.ZERO) > 0;
            if (hasDue || hasPaid) {
                loansDueCount++;
            }
            if (hasPaid) {
                loansCollectedTodayCount++;
            }
            if (hasDue) {
                loansPendingCount++;
            }
        }
        BigDecimal netMovement = Money.scale(collectedToday.subtract(eval.priorDayReversedTodayAmount()));
        return new CollectionSummaryDto(
            today,
            todayEmiDue,
            overdueEarlierDue,
            penaltyDue,
            totalDue,
            collectedToday,
            eval.priorDayReversedTodayAmount(),
            eval.reversedTodayAmount(),
            netMovement,
            Money.scale(cashCollectedByMeToday),
            loansDueCount,
            loansCollectedTodayCount,
            loansPendingCount);
    }

    private List<DueLoanRow> hydrateDueRows(LoanType loanType, List<EvaluatedLoan> slice, LocalDate today) {
        if (slice.isEmpty()) {
            return List.of();
        }
        List<Long> loanIds = slice.stream().map(e -> e.loan().getId()).toList();
        Set<Long> borrowerIds = slice.stream().map(e -> e.loan().getBorrowerId()).collect(Collectors.toSet());
        Set<Long> branchIds = slice.stream().map(e -> e.loan().getBranchId()).collect(Collectors.toSet());

        Map<Long, BorrowerSummary> borrowers = borrowerNamePort.detailsOf(loanType, borrowerIds);
        Map<Long, String> branchNames = branchReadService.namesOf(branchIds);
        Map<Long, LoanHolder> holders = loanOwnership.holdersOf(loanType, loanIds, today);

        List<DueLoanRow> rows = new ArrayList<>(slice.size());
        for (EvaluatedLoan item : slice) {
            LoanAccountBase loan = item.loan();
            BorrowerSummary borrower = borrowers.get(loan.getBorrowerId());
            LoanHolder holder = holders.get(loan.getId());
            rows.add(new DueLoanRow(
                loan.getId(),
                loan.getLoanNumber(),
                loan.getBorrowerId(),
                borrower != null ? borrower.name() : null,
                borrower != null ? borrower.phone() : null,
                loan.getBranchId(),
                branchNames.getOrDefault(loan.getBranchId(), ""),
                loan.getStatus(),
                holder != null ? holder.agentUserId() : null,
                holder != null ? holder.agentName() : null,
                Money.scale(loan.getInstalmentAmount()),
                item.todayEmiDue(),
                item.overdueEarlierDue(),
                item.instalmentDue(),
                item.instalmentOutstanding(),
                item.penaltyDue(),
                item.bounceDue(),
                item.feeDue(),
                item.chargesDue(),
                item.totalDue(),
                item.maxCollectible(),
                item.overdueInstalments(),
                item.nextDueDate(),
                item.paidToday(),
                item.collectionStatus(),
                item.pastTenure(),
                loan.getEndDate()));
        }
        return rows;
    }

    private List<CollectionHistoryRow> hydrateHistoryRows(
        LoanType loanType,
        LedgerRepositorySet repos,
        List<? extends LoanReceiptBase> receipts
    ) {
        Set<Long> loanIds = new HashSet<>();
        List<Long> receiptIds = new ArrayList<>(receipts.size());
        Set<Long> staffIds = new HashSet<>();
        for (LoanReceiptBase r : receipts) {
            loanIds.add(r.getLoanId());
            receiptIds.add(r.getId());
            staffIds.add(r.getCollectedBy());
            staffIds.add(r.getRecordedBy());
        }

        Map<Long, LoanAccountBase> loansById = repos.accounts().findAllById(loanIds).stream()
            .collect(Collectors.toMap(LoanAccountBase::getId, Function.identity()));
        Map<Long, List<LoanAllocationBase>> allocsByReceipt = repos.allocations().findByReceiptIdIn(receiptIds)
            .stream()
            .collect(Collectors.groupingBy(LoanAllocationBase::getReceiptId));
        Set<Long> reversedIds = new HashSet<>(repos.receipts().findReversedReceiptIds(receiptIds));

        Set<Long> borrowerIds = loansById.values().stream()
            .map(LoanAccountBase::getBorrowerId)
            .collect(Collectors.toSet());
        Set<Long> branchIds = loansById.values().stream()
            .map(LoanAccountBase::getBranchId)
            .collect(Collectors.toSet());

        Map<Long, BorrowerSummary> borrowers = borrowerNamePort.detailsOf(loanType, borrowerIds);
        Map<Long, String> branchNames = branchReadService.namesOf(branchIds);
        Map<Long, String> staffNames = staffReadService.displayNames(staffIds);
        Map<String, String> modeLabels = PostingSupport.paymentModeLabels(lookupService);

        List<CollectionHistoryRow> rows = new ArrayList<>(receipts.size());
        for (LoanReceiptBase r : receipts) {
            LoanAccountBase loan = loansById.get(r.getLoanId());
            BorrowerSummary borrower = loan != null ? borrowers.get(loan.getBorrowerId()) : null;
            String branchName = loan != null ? branchNames.getOrDefault(loan.getBranchId(), "") : "";
            rows.add(new CollectionHistoryRow(
                r.getLoanId(),
                loan != null ? loan.getLoanNumber() : "",
                borrower != null ? borrower.name() : null,
                branchName,
                PostingSupport.buildReceiptSummary(
                    r,
                    allocsByReceipt.getOrDefault(r.getId(), List.of()),
                    reversedIds.contains(r.getId()),
                    staffNames,
                    modeLabels)));
        }
        return rows;
    }

    private static Comparator<EvaluatedLoan> duesComparator(DuesSort sort) {
        return switch (sort) {
            case TOTAL_DUE_DESC -> Comparator.comparing(EvaluatedLoan::totalDue).reversed()
                .thenComparing(e -> e.loan().getLoanNumber(), Comparator.nullsLast(String::compareTo));
            case LOAN_NUMBER_ASC -> Comparator.comparing(
                e -> e.loan().getLoanNumber(), Comparator.nullsLast(String::compareTo));
            case OVERDUE_INSTALMENTS_DESC -> Comparator.comparingInt(EvaluatedLoan::overdueInstalments).reversed()
                .thenComparing(e -> e.loan().getLoanNumber(), Comparator.nullsLast(String::compareTo));
        };
    }

    private static CollectionSummaryDto zeroSummary(LocalDate today, BigDecimal cashCollected) {
        BigDecimal zero = Money.scale(BigDecimal.ZERO);
        return new CollectionSummaryDto(
            today, zero, zero, zero, zero, zero, zero, zero, zero,
            Money.scale(cashCollected), 0L, 0L, 0L);
    }

    private static LoanType requireWorkspace(CurrentUser user) {
        if (user.loanType() == null) {
            throw new ForbiddenException("Active workspace is required");
        }
        return user.loanType();
    }

    private static Class<? extends LoanAccountBase> accountEntityClass(LoanType loanType) {
        return loanType == LoanType.BUSINESS ? BusinessLoanAccount.class : GroupLoanAccount.class;
    }

    private static Class<? extends LoanReceiptBase> receiptEntityClass(LoanType loanType) {
        return loanType == LoanType.BUSINESS ? BusinessLoanReceipt.class : GroupLoanReceipt.class;
    }

    private static List<List<Long>> partition(List<Long> ids, int chunkSize) {
        if (ids.size() <= chunkSize) {
            return List.of(ids);
        }
        List<List<Long>> chunks = new ArrayList<>((ids.size() + chunkSize - 1) / chunkSize);
        for (int i = 0; i < ids.size(); i += chunkSize) {
            chunks.add(ids.subList(i, Math.min(i + chunkSize, ids.size())));
        }
        return chunks;
    }

    private record ResolvedHoldScope(Set<Long> heldLoanIds, boolean emptyScope) {
    }

    private record EvaluatedLoan(
        LoanAccountBase loan,
        BigDecimal todayEmiDue,
        BigDecimal overdueEarlierDue,
        BigDecimal instalmentDue,
        BigDecimal instalmentOutstanding,
        BigDecimal penaltyDue,
        BigDecimal bounceDue,
        BigDecimal feeDue,
        BigDecimal chargesDue,
        BigDecimal totalDue,
        BigDecimal maxCollectible,
        int overdueInstalments,
        LocalDate nextDueDate,
        BigDecimal paidToday,
        DueLoanStatus collectionStatus,
        boolean pastTenure
    ) {
    }

    private record EvaluationContext(
        List<EvaluatedLoan> loans,
        BigDecimal reversedTodayAmount,
        BigDecimal priorDayReversedTodayAmount
    ) {
    }
}
