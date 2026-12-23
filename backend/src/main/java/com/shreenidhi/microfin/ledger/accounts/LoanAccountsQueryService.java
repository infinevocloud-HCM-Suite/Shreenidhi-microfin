package com.shreenidhi.microfin.ledger.accounts;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ForbiddenException;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.common.money.Money;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.ScopeFilter;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.masters.BranchReadService;
import com.shreenidhi.microfin.core.products.ProductCatalog;
import com.shreenidhi.microfin.core.products.ProductCatalog.ProductTerms;
import com.shreenidhi.microfin.ledger.LedgerRepositories;
import com.shreenidhi.microfin.ledger.LedgerRepositorySet;
import com.shreenidhi.microfin.ledger.LoanScopeGuard;
import com.shreenidhi.microfin.ledger.accounts.LoanAccountFilter.SortSpec;
import com.shreenidhi.microfin.ledger.accounts.LoanAccountFilter.Validated;
import com.shreenidhi.microfin.ledger.accounts.LoanAccountMetricsSupport.LiveMetrics;
import com.shreenidhi.microfin.ledger.accounts.api.LoanAccountRow;
import com.shreenidhi.microfin.ledger.accounts.api.LoanFilterOptionsDto;
import com.shreenidhi.microfin.ledger.accounts.api.LoanFilterOptionsDto.ProductOption;
import com.shreenidhi.microfin.ledger.domain.InstallmentStatus;
import com.shreenidhi.microfin.ledger.domain.LoanAccountBase;
import com.shreenidhi.microfin.ledger.domain.LoanAccountRepository;
import com.shreenidhi.microfin.ledger.domain.LoanChargeBase;
import com.shreenidhi.microfin.ledger.domain.LoanInstallmentBase;
import com.shreenidhi.microfin.ledger.domain.LoanReceiptRepository.LoanReceiptTotal;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.posting.BorrowerNamePort;
import com.shreenidhi.microfin.ledger.posting.BorrowerNamePort.BorrowerSummary;
import com.shreenidhi.microfin.ledger.posting.ChargeBalance;
import com.shreenidhi.microfin.ledger.posting.LoanOwnership;
import com.shreenidhi.microfin.ledger.posting.LoanOwnership.LoanHolder;
import com.shreenidhi.microfin.ledger.posting.PostingSupport;
import com.shreenidhi.microfin.ledger.status.LoanStatusEvaluator;
import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Order;
import jakarta.persistence.criteria.Predicate;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Read-only query service for loan accounts list, filter options, and chunked export hydration (T-21). */
@Service
@RequiredArgsConstructor
public class LoanAccountsQueryService {

    static final int EXPORT_CHUNK_SIZE = 500;
    private static final int DEFAULT_PAGE_SIZE = 20;
    private static final int MAX_PAGE_SIZE = 100;
    private static final int MIN_SEARCH_LENGTH = 2;
    private static final int MAX_SEARCH_LENGTH = 60;
    private static final Set<String> ALLOWED_SORTS = Set.of(
        "disbursedOn", "loanNumber", "principal", "endDate", "closedOn");

    private final LedgerRepositories ledgerRepositories;
    private final EntityManager entityManager;
    private final LoanScopeGuard loanScopeGuard;
    private final ProductCatalog productCatalog;
    private final BorrowerNamePort borrowerNamePort;
    private final BranchReadService branchReadService;
    private final LoanOwnership loanOwnership;
    private final Clock clock;

    @Transactional(readOnly = true)
    public LoanFilterOptionsDto filterOptions(CurrentUser user) {
        Objects.requireNonNull(user, "user must not be null");
        LoanType loanType = requireWorkspace(user);
        loanScopeGuard.resolveScope(user, LoanAccountPermissions.LOAN_ACCOUNT_VIEW);

        List<ProductOption> products = productCatalog.productsFor(loanType).stream()
            .map(p -> new ProductOption(p.productId(), p.name(), p.active()))
            .toList();
        return new LoanFilterOptionsDto(products, List.of(LoanStatus.values()));
    }

    @Transactional(readOnly = true)
    public Page<LoanAccountRow> page(CurrentUser user, LoanAccountFilter rawFilter, int page, int size) {
        Objects.requireNonNull(user, "user must not be null");
        LoanType loanType = requireWorkspace(user);
        ScopeFilter scope = loanScopeGuard.resolveScope(user, LoanAccountPermissions.LOAN_ACCOUNT_VIEW);
        if (rawFilter.branchId() != null) {
            scope.assertBranch(rawFilter.branchId());
        }
        validatePageParams(page, size);

        LocalDate today = AppTime.today(clock);
        List<ProductTerms> workspaceProducts = productCatalog.productsFor(loanType);
        Validated filter = validateFilter(rawFilter, workspaceProducts);

        Set<Long> heldIds = resolveHeldIdsIfOwn(scope, loanType, today);
        if (hasEmptyScopeResult(scope, heldIds)) {
            return Page.empty(PageRequest.of(page, size));
        }

        LedgerRepositorySet repos = ledgerRepositories.forType(loanType);
        Set<Long> matchedBorrowers = filter.q() != null
            ? borrowerNamePort.matchingIds(loanType, filter.q())
            : Set.of();

        return executePagedQuery(
            repos.accounts(),
            loanType,
            repos,
            scope,
            heldIds,
            filter,
            matchedBorrowers,
            workspaceProducts,
            page,
            size,
            today);
    }

    QueryPlan prepareExportPlan(CurrentUser user, LoanAccountFilter rawFilter) {
        Objects.requireNonNull(user, "user must not be null");
        LoanType loanType = requireWorkspace(user);
        ScopeFilter scope = loanScopeGuard.resolveScope(user, LoanAccountPermissions.LOAN_ACCOUNT_VIEW);
        if (rawFilter.branchId() != null) {
            scope.assertBranch(rawFilter.branchId());
        }
        List<ProductTerms> workspaceProducts = productCatalog.productsFor(loanType);
        Validated filter = validateFilter(rawFilter, workspaceProducts);
        LocalDate today = AppTime.today(clock);
        Set<Long> heldIds = resolveHeldIdsIfOwn(scope, loanType, today);
        boolean emptyScope = hasEmptyScopeResult(scope, heldIds);
        LedgerRepositorySet repos = ledgerRepositories.forType(loanType);
        Set<Long> matchedBorrowers = (!emptyScope && filter.q() != null)
            ? borrowerNamePort.matchingIds(loanType, filter.q())
            : Set.of();
        long count = emptyScope
            ? 0L
            : countWithSpec(repos.accounts(), scope, heldIds, filter, matchedBorrowers);
        return new QueryPlan(loanType, scope, heldIds, filter, matchedBorrowers, workspaceProducts, today, count, emptyScope);
    }

    @Transactional(readOnly = true, timeout = 30)
    public void streamChunks(QueryPlan plan, Consumer<LoanAccountRow> rowConsumer) {
        if (plan.emptyScope() || plan.count() == 0) {
            return;
        }
        LedgerRepositorySet repos = ledgerRepositories.forType(plan.loanType());
        Map<Long, String> productNames = toProductNameMap(plan.workspaceProducts());
        int pageIndex = 0;
        long seen = 0;
        while (seen < plan.count()) {
            Page<? extends LoanAccountBase> slice = fetchEntities(
                repos.accounts(),
                plan.scope(),
                plan.heldIds(),
                plan.filter(),
                plan.matchedBorrowers(),
                PageRequest.of(pageIndex, EXPORT_CHUNK_SIZE));
            if (slice.isEmpty()) {
                break;
            }
            List<LoanAccountRow> hydrated = hydrateRows(
                plan.loanType(), repos, slice.getContent(), productNames, plan.today());
            for (LoanAccountRow row : hydrated) {
                rowConsumer.accept(row);
            }
            seen += slice.getNumberOfElements();
            // Rows are plain DTOs by now: detach this chunk's entities so a 5,000-loan export stays bounded in memory.
            entityManager.clear();
            if (!slice.hasNext()) {
                break;
            }
            pageIndex++;
        }
    }

    private <T extends LoanAccountBase> Page<LoanAccountRow> executePagedQuery(
        LoanAccountRepository<T> accountRepo,
        LoanType loanType,
        LedgerRepositorySet repos,
        ScopeFilter scope,
        Set<Long> heldIds,
        Validated filter,
        Set<Long> matchedBorrowers,
        List<ProductTerms> workspaceProducts,
        int page,
        int size,
        LocalDate today
    ) {
        Specification<T> spec = buildSpecification(scope, heldIds, filter, matchedBorrowers);
        Page<T> entityPage = accountRepo.findAll(spec, PageRequest.of(page, size));
        if (entityPage.isEmpty()) {
            return Page.empty(entityPage.getPageable());
        }
        List<LoanAccountRow> rows = hydrateRows(
            loanType, repos, entityPage.getContent(), toProductNameMap(workspaceProducts), today);
        return new PageImpl<>(rows, entityPage.getPageable(), entityPage.getTotalElements());
    }

    private <T extends LoanAccountBase> long countWithSpec(
        LoanAccountRepository<T> accountRepo,
        ScopeFilter scope,
        Set<Long> heldIds,
        Validated filter,
        Set<Long> matchedBorrowers
    ) {
        return accountRepo.count(buildSpecification(scope, heldIds, filter, matchedBorrowers));
    }

    private <T extends LoanAccountBase> Page<T> fetchEntities(
        LoanAccountRepository<T> accountRepo,
        ScopeFilter scope,
        Set<Long> heldIds,
        Validated filter,
        Set<Long> matchedBorrowers,
        Pageable pageable
    ) {
        return accountRepo.findAll(buildSpecification(scope, heldIds, filter, matchedBorrowers), pageable);
    }

    private List<LoanAccountRow> hydrateRows(
        LoanType loanType,
        LedgerRepositorySet repos,
        List<? extends LoanAccountBase> loans,
        Map<Long, String> productNames,
        LocalDate today
    ) {
        if (loans.isEmpty()) {
            return List.of();
        }
        List<Long> allIds = loans.stream().map(LoanAccountBase::getId).toList();
        List<Long> openIds = loans.stream()
            .filter(l -> LoanStatusEvaluator.isOpen(l.getStatus()))
            .map(LoanAccountBase::getId)
            .toList();

        Map<Long, List<LoanInstallmentBase>> openInstByLoan = new HashMap<>();
        Map<Long, List<ChargeBalance>> openChargesByLoan = Map.of();
        if (!openIds.isEmpty()) {
            for (LoanInstallmentBase inst : repos.installments()
                .findByLoanIdInAndStatusNotOrderByLoanIdAscSeqNoAsc(openIds, InstallmentStatus.PAID)) {
                openInstByLoan.computeIfAbsent(inst.getLoanId(), ignored -> new ArrayList<>()).add(inst);
            }
            openChargesByLoan = PostingSupport.loadOpenChargesByLoan(repos, openIds);
        }

        Map<Long, List<LoanChargeBase>> allChargesByLoan = new HashMap<>();
        for (LoanChargeBase charge : repos.charges().findByLoanIdInOrderByLoanIdAscChargedOnAscIdAsc(allIds)) {
            allChargesByLoan.computeIfAbsent(charge.getLoanId(), ignored -> new ArrayList<>()).add(charge);
        }

        Map<Long, BigDecimal> collectedByLoan = new HashMap<>();
        for (LoanReceiptTotal row : repos.receipts().sumPostedAmountByLoanIdIn(allIds)) {
            collectedByLoan.put(row.getLoanId(), Money.scale(row.getTotal()));
        }

        Set<Long> borrowerIds = loans.stream().map(LoanAccountBase::getBorrowerId).collect(Collectors.toSet());
        Map<Long, BorrowerSummary> borrowers = borrowerNamePort.detailsOf(loanType, borrowerIds);

        Set<Long> branchIds = loans.stream().map(LoanAccountBase::getBranchId).collect(Collectors.toSet());
        Map<Long, String> branchNames = branchReadService.namesOf(branchIds);

        Map<Long, LoanHolder> holders = loanOwnership.holdersOf(loanType, allIds, today);

        BigDecimal zero = Money.scale(BigDecimal.ZERO);
        List<LoanAccountRow> rows = new ArrayList<>(loans.size());
        for (LoanAccountBase loan : loans) {
            LiveMetrics metrics = LoanAccountMetricsSupport.compute(
                loan,
                openInstByLoan.getOrDefault(loan.getId(), List.of()),
                openChargesByLoan.getOrDefault(loan.getId(), List.of()),
                allChargesByLoan.getOrDefault(loan.getId(), List.of()),
                Map.of(),
                collectedByLoan.getOrDefault(loan.getId(), zero),
                today);
            BorrowerSummary borrower = borrowers.get(loan.getBorrowerId());
            LoanHolder holder = holders.get(loan.getId());
            rows.add(new LoanAccountRow(
                loan.getId(),
                loan.getLoanNumber(),
                loan.getBorrowerId(),
                borrower != null ? borrower.customerNumber() : null,
                borrower != null ? borrower.name() : null,
                borrower != null ? borrower.phone() : null,
                loan.getBranchId(),
                branchNames.getOrDefault(loan.getBranchId(), ""),
                loan.getProductId(),
                productNames.getOrDefault(loan.getProductId(), ""),
                holder != null ? holder.agentUserId() : null,
                holder != null ? holder.agentName() : null,
                Money.scale(loan.getPrincipal()),
                loan.getInterestRate(),
                loan.getRateBasis(),
                loan.getTenureMonths(),
                loan.getRepaymentFrequency(),
                Money.scale(loan.getInstalmentAmount()),
                loan.getDisbursedOn(),
                loan.getEndDate(),
                loan.getClosedOn(),
                loan.getStatus(),
                metrics.instalmentOutstanding(),
                metrics.overdueAmount(),
                metrics.notYetDueAmount(),
                metrics.penaltyOutstanding(),
                metrics.bounceOutstanding(),
                metrics.feeOutstanding(),
                metrics.chargesOutstanding(),
                metrics.totalOutstanding(),
                metrics.totalCollected(),
                metrics.totalRebated(),
                metrics.totalWrittenOff(),
                metrics.dpd()));
        }
        return rows;
    }

    private <T extends LoanAccountBase> Specification<T> buildSpecification(
        ScopeFilter scope,
        Set<Long> heldIds,
        Validated filter,
        Set<Long> matchedBorrowers
    ) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(root.get("status").in(filter.statuses()));

            if (scope.isBranch()) {
                if (filter.branchId() != null) {
                    predicates.add(cb.equal(root.get("branchId"), filter.branchId()));
                } else {
                    predicates.add(root.get("branchId").in(scope.branchIds()));
                }
            } else if (scope.isOwn()) {
                predicates.add(root.get("id").in(heldIds));
                if (filter.branchId() != null) {
                    predicates.add(cb.equal(root.get("branchId"), filter.branchId()));
                }
            } else if (filter.branchId() != null) {
                predicates.add(cb.equal(root.get("branchId"), filter.branchId()));
            }

            if (filter.productId() != null) {
                predicates.add(cb.equal(root.get("productId"), filter.productId()));
            }
            if (filter.disbursedFrom() != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("disbursedOn"), filter.disbursedFrom()));
            }
            if (filter.disbursedTo() != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("disbursedOn"), filter.disbursedTo()));
            }
            if (filter.closedFrom() != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("closedOn"), filter.closedFrom()));
            }
            if (filter.closedTo() != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("closedOn"), filter.closedTo()));
            }
            if (filter.q() != null) {
                String pattern = "%" + escapeLike(filter.q().toLowerCase(Locale.ROOT)) + "%";
                Predicate byNumber = cb.like(cb.lower(root.get("loanNumber")), pattern, '!');
                if (matchedBorrowers.isEmpty()) {
                    predicates.add(byNumber);
                } else {
                    predicates.add(cb.or(byNumber, root.get("borrowerId").in(matchedBorrowers)));
                }
            }

            Class<?> resultType = query.getResultType();
            if (resultType != Long.class && resultType != long.class) {
                List<Order> orders = new ArrayList<>();
                SortSpec sort = filter.sort();
                if ("closedOn".equals(sort.property())) {
                    Expression<Integer> nullRank = cb.<Integer>selectCase()
                        .when(root.get("closedOn").isNull(), 1)
                        .otherwise(0);
                    orders.add(cb.asc(nullRank));
                    orders.add(sort.ascending() ? cb.asc(root.get("closedOn")) : cb.desc(root.get("closedOn")));
                } else {
                    orders.add(sort.ascending() ? cb.asc(root.get(sort.property())) : cb.desc(root.get(sort.property())));
                }
                orders.add(cb.desc(root.get("id")));
                query.orderBy(orders);
            }

            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }

    private static Validated validateFilter(LoanAccountFilter raw, List<ProductTerms> workspaceProducts) {
        Set<LoanStatus> statuses = parseStatuses(raw.rawStatuses());

        if (raw.productId() != null) {
            boolean known = workspaceProducts.stream().anyMatch(p -> p.productId().equals(raw.productId()));
            if (!known) {
                throw new RuleViolationException(
                    "INVALID_FILTER", "Product " + raw.productId() + " does not belong to active workspace");
            }
        }
        if (raw.disbursedFrom() != null && raw.disbursedTo() != null
            && raw.disbursedFrom().isAfter(raw.disbursedTo())) {
            throw new RuleViolationException("INVALID_FILTER", "disbursedFrom must not be after disbursedTo");
        }
        if (raw.closedFrom() != null && raw.closedTo() != null
            && raw.closedFrom().isAfter(raw.closedTo())) {
            throw new RuleViolationException("INVALID_FILTER", "closedFrom must not be after closedTo");
        }

        String q = null;
        if (raw.q() != null) {
            String trimmed = raw.q().trim();
            if (!trimmed.isEmpty()) {
                if (trimmed.length() < MIN_SEARCH_LENGTH || trimmed.length() > MAX_SEARCH_LENGTH) {
                    throw new RuleViolationException(
                        "INVALID_FILTER", "Search text must be between 2 and 60 characters");
                }
                q = trimmed;
            }
        }

        SortSpec sort = parseSort(raw.sort());
        return new Validated(
            q,
            raw.branchId(),
            statuses,
            raw.productId(),
            raw.disbursedFrom(),
            raw.disbursedTo(),
            raw.closedFrom(),
            raw.closedTo(),
            sort);
    }

    private static void validatePageParams(int page, int size) {
        if (page < 0) {
            throw new RuleViolationException("INVALID_FILTER", "page must be >= 0");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new RuleViolationException(
                "INVALID_PAGE_SIZE", "size must be between 1 and " + MAX_PAGE_SIZE);
        }
    }

    private static Set<LoanStatus> parseStatuses(Collection<String> rawStatuses) {
        if (rawStatuses == null || rawStatuses.isEmpty()) {
            return EnumSet.allOf(LoanStatus.class);
        }
        Set<LoanStatus> parsed = EnumSet.noneOf(LoanStatus.class);
        for (String item : rawStatuses) {
            if (item == null) {
                continue;
            }
            for (String token : item.split(",")) {
                String trimmed = token.trim();
                if (trimmed.isEmpty()) {
                    continue;
                }
                try {
                    parsed.add(LoanStatus.valueOf(trimmed.toUpperCase(Locale.ROOT)));
                } catch (IllegalArgumentException ex) {
                    throw new RuleViolationException("INVALID_FILTER", "Invalid loan status: " + trimmed);
                }
            }
        }
        return parsed.isEmpty() ? EnumSet.allOf(LoanStatus.class) : parsed;
    }

    private static SortSpec parseSort(String rawSort) {
        if (rawSort == null || rawSort.isBlank()) {
            return new SortSpec("disbursedOn", false);
        }
        String[] parts = rawSort.trim().split(",");
        if (parts.length != 2) {
            throw new RuleViolationException("INVALID_FILTER", "Unsupported sort: " + rawSort);
        }
        String property = parts[0].trim();
        if (!ALLOWED_SORTS.contains(property)) {
            throw new RuleViolationException("INVALID_FILTER", "Unsupported sort property: " + property);
        }
        String dir = parts[1].trim().toLowerCase(Locale.ROOT);
        boolean ascending;
        if ("asc".equals(dir)) {
            ascending = true;
        } else if ("desc".equals(dir)) {
            ascending = false;
        } else {
            throw new RuleViolationException("INVALID_FILTER", "Unsupported sort direction: " + dir);
        }
        return new SortSpec(property, ascending);
    }

    private Set<Long> resolveHeldIdsIfOwn(ScopeFilter scope, LoanType loanType, LocalDate today) {
        if (!scope.isOwn()) {
            return Set.of();
        }
        return loanOwnership.heldLoanIds(loanType, scope.userId(), today);
    }

    private static boolean hasEmptyScopeResult(ScopeFilter scope, Set<Long> heldIds) {
        return (scope.isBranch() && scope.branchIds().isEmpty())
            || (scope.isOwn() && heldIds.isEmpty());
    }

    private static LoanType requireWorkspace(CurrentUser user) {
        LoanType loanType = user.loanType();
        if (loanType == null) {
            throw new ForbiddenException("Active workspace is required");
        }
        return loanType;
    }

    private static Map<Long, String> toProductNameMap(List<ProductTerms> products) {
        return products.stream()
            .collect(Collectors.toMap(ProductTerms::productId, ProductTerms::name, (a, b) -> a));
    }

    private static String escapeLike(String raw) {
        return raw.replace("!", "!!").replace("%", "!%").replace("_", "!_");
    }

    record QueryPlan(
        LoanType loanType,
        ScopeFilter scope,
        Set<Long> heldIds,
        Validated filter,
        Set<Long> matchedBorrowers,
        List<ProductTerms> workspaceProducts,
        LocalDate today,
        long count,
        boolean emptyScope
    ) {
    }
}

