package com.shreenidhi.microfin.ledger.posting;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ForbiddenException;
import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.common.money.Money;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.ScopeFilter;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.identity.StaffReadService;
import com.shreenidhi.microfin.core.masters.BranchReadService;
import com.shreenidhi.microfin.core.products.ProductCatalog;
import com.shreenidhi.microfin.core.settings.LookupService;
import com.shreenidhi.microfin.ledger.LedgerRepositories;
import com.shreenidhi.microfin.ledger.LedgerRepositorySet;
import com.shreenidhi.microfin.ledger.domain.LoanAccountBase;
import com.shreenidhi.microfin.ledger.domain.LoanAllocationBase;
import com.shreenidhi.microfin.ledger.domain.LoanReceiptBase;
import com.shreenidhi.microfin.ledger.domain.ReceiptStatus;
import com.shreenidhi.microfin.ledger.posting.api.LoanLookup;
import com.shreenidhi.microfin.ledger.posting.api.ReceiptResponse;
import com.shreenidhi.microfin.ledger.posting.api.ReceiptResponse.ReversalOptions;
import com.shreenidhi.microfin.ledger.posting.api.ReceiptSummary;
import java.math.BigDecimal;
import java.time.Clock;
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

/** Read-only queries for collection receipts and loan lookup, enforced with {@code collection.view} scope. */
@Service
@RequiredArgsConstructor
public class ReceiptQueryService {

    private final LedgerRepositories ledgerRepositories;
    private final StaffReadService staffReadService;
    private final BranchReadService branchReadService;
    private final BorrowerNamePort borrowerNamePort;
    private final LoanOwnership loanOwnership;
    private final LookupService lookupService;
    private final ProductCatalog productCatalog;
    private final ReversalOptionsProvider reversalOptionsProvider;
    private final Clock clock;

    @Transactional(readOnly = true)
    public ReceiptResponse get(LoanType loanType, Long receiptId, CurrentUser user) {
        Objects.requireNonNull(user, "user must not be null");
        LoanType effectiveType = requireWorkspace(loanType);
        LedgerRepositorySet repos = ledgerRepositories.forType(effectiveType);

        ScopeFilter scope = PostingSupport.resolveScope(user, CollectionPermissions.COLLECTION_VIEW);
        LoanReceiptBase receipt = repos.receipts().findById(receiptId)
            .orElseThrow(() -> new NotFoundException("Receipt", receiptId));
        LoanAccountBase loan = repos.accounts().findById(receipt.getLoanId())
            .orElseThrow(() -> new NotFoundException("Receipt", receiptId));

        PostingSupport.assertLoanInScope(
            scope, effectiveType, loan, receipt.getReceiptDate(), loanOwnership, "Receipt", receiptId);

        List<? extends LoanAllocationBase> allocations = repos.allocations().findByReceiptId(receipt.getId());
        ReversalOptions options = reversalOptionsProvider.optionsFor(effectiveType, receipt, loan, user);
        return PostingSupport.buildReceiptResponse(
            effectiveType,
            repos,
            loan,
            receipt,
            allocations,
            null,
            false,
            options,
            staffReadService,
            branchReadService,
            borrowerNamePort,
            lookupService
        );
    }

    @Transactional(readOnly = true)
    public ReceiptResponse receiptByNumber(LoanType loanType, String receiptNumber, CurrentUser user) {
        Objects.requireNonNull(user, "user must not be null");
        LoanType effectiveType = requireWorkspace(loanType);
        LedgerRepositorySet repos = ledgerRepositories.forType(effectiveType);

        ScopeFilter scope = PostingSupport.resolveScope(user, CollectionPermissions.COLLECTION_VIEW);
        String trimmed = receiptNumber == null ? "" : receiptNumber.trim();
        LoanReceiptBase receipt = repos.receipts().findByReceiptNumber(trimmed)
            .orElseThrow(() -> new NotFoundException("Receipt", trimmed));
        LoanAccountBase loan = repos.accounts().findById(receipt.getLoanId())
            .orElseThrow(() -> new NotFoundException("Receipt", trimmed));

        PostingSupport.assertLoanInScope(
            scope, effectiveType, loan, receipt.getReceiptDate(), loanOwnership, "Receipt", trimmed);

        List<? extends LoanAllocationBase> allocations = repos.allocations().findByReceiptId(receipt.getId());
        ReversalOptions options = reversalOptionsProvider.optionsFor(effectiveType, receipt, loan, user);
        return PostingSupport.buildReceiptResponse(
            effectiveType,
            repos,
            loan,
            receipt,
            allocations,
            null,
            false,
            options,
            staffReadService,
            branchReadService,
            borrowerNamePort,
            lookupService
        );
    }

    @Transactional(readOnly = true)
    public Page<ReceiptSummary> list(LoanType loanType, Long loanId, Pageable pageable, CurrentUser user) {
        Objects.requireNonNull(user, "user must not be null");
        LoanType effectiveType = requireWorkspace(loanType);
        LedgerRepositorySet repos = ledgerRepositories.forType(effectiveType);

        ScopeFilter scope = PostingSupport.resolveScope(user, CollectionPermissions.COLLECTION_VIEW);
        LoanAccountBase loan = repos.accounts().findById(loanId)
            .orElseThrow(() -> new NotFoundException("Loan", loanId));
        PostingSupport.assertLoanInScope(scope, effectiveType, loan, AppTime.today(clock), loanOwnership);

        Pageable sorted = PageRequest.of(
            pageable.getPageNumber(),
            pageable.getPageSize(),
            Sort.by(Sort.Order.desc("receiptDate"), Sort.Order.desc("id")));
        Page<? extends LoanReceiptBase> page = repos.receipts().findByLoanId(loanId, sorted);
        if (page.isEmpty()) {
            return page.map(r -> null);
        }

        List<Long> receiptIds = page.getContent().stream().map(LoanReceiptBase::getId).toList();
        Map<Long, List<LoanAllocationBase>> allocsByReceipt = repos.allocations().findByReceiptIdIn(receiptIds)
            .stream()
            .collect(Collectors.groupingBy(LoanAllocationBase::getReceiptId));
        Set<Long> reversedIds = new HashSet<>(repos.receipts().findReversedReceiptIds(receiptIds));
        Set<Long> staffIds = new HashSet<>();
        for (LoanReceiptBase r : page.getContent()) {
            staffIds.add(r.getCollectedBy());
            staffIds.add(r.getRecordedBy());
        }
        Map<Long, String> staffNames = staffReadService.displayNames(staffIds);
        Map<String, String> modeLabels = PostingSupport.paymentModeLabels(lookupService);

        BigDecimal zero = Money.scale(BigDecimal.ZERO);
        return page.map(r -> {
            Map<String, BigDecimal> sums = new HashMap<>();
            for (LoanAllocationBase alloc : allocsByReceipt.getOrDefault(r.getId(), List.of())) {
                sums.merge(alloc.getKind().name(), Money.scale(alloc.getAmount()), BigDecimal::add);
            }
            ReceiptStatus status = reversedIds.contains(r.getId()) ? ReceiptStatus.REVERSED : r.getStatus();
            return new ReceiptSummary(
                r.getId(),
                r.getReceiptNumber(),
                r.getReceiptDate(),
                r.getRecordedAt(),
                Money.scale(r.getAmount()),
                r.getMode(),
                PostingSupport.modeLabel(modeLabels, r.getMode()),
                r.getReference(),
                r.isEmiOnly(),
                status,
                r.getCollectedBy(),
                staffNames.getOrDefault(r.getCollectedBy(), ""),
                r.getRecordedBy(),
                staffNames.getOrDefault(r.getRecordedBy(), ""),
                Money.scale(sums.getOrDefault("PENALTY", zero)),
                Money.scale(sums.getOrDefault("FEE", zero)),
                Money.scale(sums.getOrDefault("INTEREST", zero)),
                Money.scale(sums.getOrDefault("PRINCIPAL", zero)),
                r.getReversesReceiptId() != null
            );
        });
    }

    @Transactional(readOnly = true)
    public LoanLookup byNumber(LoanType loanType, String loanNumber, CurrentUser user) {
        Objects.requireNonNull(user, "user must not be null");
        LoanType effectiveType = requireWorkspace(loanType);
        LedgerRepositorySet repos = ledgerRepositories.forType(effectiveType);

        ScopeFilter scope = PostingSupport.resolveScope(user, CollectionPermissions.COLLECTION_VIEW);
        String trimmed = loanNumber == null ? "" : loanNumber.trim();
        if (trimmed.isEmpty()) {
            throw new NotFoundException("Loan", "");
        }
        LoanAccountBase loan = repos.accounts().findByLoanNumber(trimmed)
            .orElseThrow(() -> new NotFoundException("Loan", trimmed));
        PostingSupport.assertLoanInScope(
            scope, effectiveType, loan, AppTime.today(clock), loanOwnership, "Loan", trimmed);

        String borrowerName = borrowerNamePort.nameOf(effectiveType, loan.getBorrowerId()).orElse(null);
        String branchName = branchReadService.nameOf(loan.getBranchId()).orElse("");
        String productName = productCatalog.termsOf(loan.getProductId()).name();

        return new LoanLookup(
            loan.getId(),
            loan.getLoanNumber(),
            borrowerName,
            loan.getBranchId(),
            branchName,
            loan.getStatus(),
            productName,
            Money.scale(loan.getInstalmentAmount()),
            loan.getCachedOutstanding() == null ? null : Money.scale(loan.getCachedOutstanding())
        );
    }

    private static LoanType requireWorkspace(LoanType loanType) {
        if (loanType == null) {
            throw new ForbiddenException("Active workspace is required");
        }
        return loanType;
    }
}
