package com.shreenidhi.microfin.ledger.foreclosure;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.common.money.Money;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.ScopeFilter;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.identity.StaffReadService;
import com.shreenidhi.microfin.core.masters.BranchReadService;
import com.shreenidhi.microfin.core.products.ProductCatalog;
import com.shreenidhi.microfin.core.products.ProductCatalog.ProductTerms;
import com.shreenidhi.microfin.ledger.LedgerRepositories;
import com.shreenidhi.microfin.ledger.LedgerRepositorySet;
import com.shreenidhi.microfin.ledger.LoanScopeGuard;
import com.shreenidhi.microfin.ledger.domain.ForeclosureBase;
import com.shreenidhi.microfin.ledger.domain.ForeclosureStatus;
import com.shreenidhi.microfin.ledger.domain.LoanAccountBase;
import com.shreenidhi.microfin.ledger.foreclosure.api.ForeclosurePreviewResponse;
import com.shreenidhi.microfin.ledger.foreclosure.api.ForeclosureResponse;
import com.shreenidhi.microfin.ledger.foreclosure.api.ForeclosureRow;
import com.shreenidhi.microfin.ledger.posting.BorrowerNamePort;
import com.shreenidhi.microfin.ledger.posting.LoanOwnership;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Read-only query service for foreclosure lists, details, and loan history (T-12 §6–7). */
@Service
@RequiredArgsConstructor
public class ForeclosureQueryService {

    private final LedgerRepositories ledgerRepositories;
    private final LoanScopeGuard loanScopeGuard;
    private final LoanOwnership loanOwnership;
    private final ProductCatalog productCatalog;
    private final StaffReadService staffReadService;
    private final BranchReadService branchReadService;
    private final BorrowerNamePort borrowerNamePort;
    private final Clock clock;

    @Transactional(readOnly = true)
    public Page<ForeclosureRow> list(Collection<ForeclosureStatus> statuses, Pageable pageable, CurrentUser user) {
        Objects.requireNonNull(user, "user must not be null");
        LoanType loanType = ForeclosureSupport.requireWorkspace(user);
        LedgerRepositorySet repos = ledgerRepositories.forType(loanType);
        ScopeFilter scope = loanScopeGuard.resolveScope(user, ForeclosurePermissions.FORECLOSURE_VIEW);

        Collection<ForeclosureStatus> effectiveStatuses = (statuses == null || statuses.isEmpty())
            ? List.of(ForeclosureStatus.REQUESTED, ForeclosureStatus.APPROVED)
            : statuses;

        Sort sort = Sort.by(Sort.Order.desc("requestedAt"), Sort.Order.desc("id"));
        Pageable sorted = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), sort);

        LocalDate today = AppTime.today(clock);
        Collection<Long> branchIds = null;
        Collection<Long> loanIdsScope = null;
        if (scope.isBranch()) {
            if (scope.branchIds().isEmpty()) {
                return Page.empty(sorted);
            }
            branchIds = scope.branchIds();
        } else if (scope.isOwn()) {
            Set<Long> held = loanOwnership.heldLoanIds(loanType, scope.userId(), today);
            if (held.isEmpty()) {
                return Page.empty(sorted);
            }
            loanIdsScope = held;
        }

        Page<? extends ForeclosureBase> page =
            repos.foreclosures().search(effectiveStatuses, branchIds, null, loanIdsScope, sorted);
        if (page.isEmpty()) {
            return page.map(f -> null);
        }

        Set<Long> loanIds = new HashSet<>();
        Set<Long> staffIds = new HashSet<>();
        for (ForeclosureBase f : page.getContent()) {
            loanIds.add(f.getLoanId());
            staffIds.add(f.getRequestedBy());
        }
        Map<Long, LoanAccountBase> loans = repos.accounts().findAllById(loanIds).stream()
            .collect(Collectors.toMap(LoanAccountBase::getId, l -> l));
        Map<Long, String> staffNames = staffReadService.displayNames(staffIds);
        Set<Long> loanBranchIds = loans.values().stream()
            .map(LoanAccountBase::getBranchId)
            .filter(Objects::nonNull)
            .collect(Collectors.toSet());
        Map<Long, String> branchNames = loanBranchIds.isEmpty() ? Map.of() : branchReadService.namesOf(loanBranchIds);
        Map<Long, String> borrowerNames = new HashMap<>();
        for (LoanAccountBase l : loans.values()) {
            borrowerNames.computeIfAbsent(l.getBorrowerId(),
                id -> borrowerNamePort.nameOf(loanType, id).orElse(null));
        }

        return page.map(f -> {
            LoanAccountBase loan = loans.get(f.getLoanId());
            String branchName = loan != null ? branchNames.getOrDefault(loan.getBranchId(), "") : "";
            String borrowerName = loan != null ? borrowerNames.get(loan.getBorrowerId()) : null;
            return new ForeclosureRow(
                f.getId(),
                f.getLoanId(),
                loan != null ? loan.getLoanNumber() : "",
                borrowerName,
                branchName,
                f.getStatus(),
                f.getRequestedOn(),
                f.getRequestedBy(),
                staffNames.getOrDefault(f.getRequestedBy(), ""),
                f.getRequestedAt(),
                f.getApprovedOn(),
                Money.scale(f.getRebateAmount()),
                Money.scale(f.getSettlementAmount()),
                ForeclosureSupport.isExpired(f, today),
                ForeclosureSupport.canApprove(f, loanType, loan, today, user, loanScopeGuard),
                ForeclosureSupport.canSettle(f, loanType, loan, today, user, loanScopeGuard),
                ForeclosureSupport.canWithdraw(f, loanType, loan, today, user, loanScopeGuard)
            );
        });
    }

    @Transactional(readOnly = true)
    public ForeclosureResponse detail(Long id, CurrentUser user) {
        Objects.requireNonNull(user, "user must not be null");
        LoanType loanType = ForeclosureSupport.requireWorkspace(user);
        LedgerRepositorySet repos = ledgerRepositories.forType(loanType);
        ScopeFilter scope = loanScopeGuard.resolveScope(user, ForeclosurePermissions.FORECLOSURE_VIEW);

        ForeclosureBase fcl = repos.foreclosures().findById(id)
            .orElseThrow(() -> new NotFoundException("Foreclosure", id));
        LoanAccountBase loan = repos.accounts().findById(fcl.getLoanId())
            .orElseThrow(() -> new NotFoundException("Foreclosure", id));
        LocalDate today = AppTime.today(clock);
        if (!loanScopeGuard.isLoanInScope(scope, loanType, loan, today)) {
            throw new NotFoundException("Foreclosure", id);
        }

        return buildSingleResponse(loanType, repos, fcl, loan, today, user, true);
    }

    @Transactional(readOnly = true)
    public List<ForeclosureResponse> forLoan(Long loanId, CurrentUser user) {
        Objects.requireNonNull(user, "user must not be null");
        LoanType loanType = ForeclosureSupport.requireWorkspace(user);
        LedgerRepositorySet repos = ledgerRepositories.forType(loanType);
        ScopeFilter scope = loanScopeGuard.resolveScope(user, ForeclosurePermissions.FORECLOSURE_VIEW);

        LoanAccountBase loan = repos.accounts().findById(loanId)
            .orElseThrow(() -> new NotFoundException("Loan", loanId));
        LocalDate today = AppTime.today(clock);
        loanScopeGuard.assertLoanInScope(scope, loanType, loan, today);

        List<? extends ForeclosureBase> rows = repos.foreclosures().findByLoanIdOrderByIdDesc(loanId);
        if (rows.isEmpty()) {
            return List.of();
        }
        ProductTerms terms = productCatalog.termsOf(loan.getProductId());
        String borrowerName = borrowerNamePort.nameOf(loanType, loan.getBorrowerId()).orElse(null);
        String branchName = branchReadService.nameOf(loan.getBranchId()).orElse("");

        Set<Long> staffIds = new HashSet<>();
        for (ForeclosureBase f : rows) {
            staffIds.add(f.getRequestedBy());
            if (f.getDecidedBy() != null) {
                staffIds.add(f.getDecidedBy());
            }
            if (f.getSettledBy() != null) {
                staffIds.add(f.getSettledBy());
            }
        }
        Map<Long, String> staffNames = staffReadService.displayNames(staffIds);
        ForeclosurePreviewResponse currentPreview = null;
        boolean hasOpen = rows.stream()
            .anyMatch(f -> f.getStatus() == ForeclosureStatus.REQUESTED || f.getStatus() == ForeclosureStatus.APPROVED);
        if (hasOpen) {
            currentPreview = ForeclosureSupport.safeCurrentPreview(
                loanType, repos, loan, productCatalog, today, borrowerNamePort, branchReadService);
        }

        final ForeclosurePreviewResponse openPreview = currentPreview;
        return rows.stream()
            .map(f -> {
                boolean isOpen = f.getStatus() == ForeclosureStatus.REQUESTED
                    || f.getStatus() == ForeclosureStatus.APPROVED;
                return ForeclosureSupport.toResponse(
                    loanType,
                    repos,
                    f,
                    loan,
                    terms,
                    staffNames,
                    borrowerName,
                    branchName,
                    isOpen ? openPreview : null,
                    today,
                    user,
                    loanScopeGuard
                );
            })
            .toList();
    }

    private ForeclosureResponse buildSingleResponse(
        LoanType loanType,
        LedgerRepositorySet repos,
        ForeclosureBase fcl,
        LoanAccountBase loan,
        LocalDate today,
        CurrentUser user,
        boolean includeCurrentWhenOpen
    ) {
        ProductTerms terms = productCatalog.termsOf(loan.getProductId());
        String borrowerName = borrowerNamePort.nameOf(loanType, loan.getBorrowerId()).orElse(null);
        String branchName = branchReadService.nameOf(loan.getBranchId()).orElse("");

        Set<Long> staffIds = new HashSet<>();
        staffIds.add(fcl.getRequestedBy());
        if (fcl.getDecidedBy() != null) {
            staffIds.add(fcl.getDecidedBy());
        }
        if (fcl.getSettledBy() != null) {
            staffIds.add(fcl.getSettledBy());
        }
        Map<Long, String> staffNames = staffReadService.displayNames(staffIds);

        ForeclosurePreviewResponse currentPreview = null;
        boolean isOpen = fcl.getStatus() == ForeclosureStatus.REQUESTED
            || fcl.getStatus() == ForeclosureStatus.APPROVED;
        if (includeCurrentWhenOpen && isOpen) {
            currentPreview = ForeclosureSupport.safeCurrentPreview(
                loanType, repos, loan, productCatalog, today, borrowerNamePort, branchReadService);
        }

        return ForeclosureSupport.toResponse(
            loanType,
            repos,
            fcl,
            loan,
            terms,
            staffNames,
            borrowerName,
            branchName,
            currentPreview,
            today,
            user,
            loanScopeGuard
        );
    }
}
