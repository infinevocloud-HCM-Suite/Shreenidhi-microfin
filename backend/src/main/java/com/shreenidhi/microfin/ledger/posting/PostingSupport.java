package com.shreenidhi.microfin.ledger.posting;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ForbiddenException;
import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.common.money.Money;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.security.ScopeFilter;
import com.shreenidhi.microfin.core.identity.StaffReadService;
import com.shreenidhi.microfin.core.masters.BranchReadService;
import com.shreenidhi.microfin.core.settings.LookupService;
import com.shreenidhi.microfin.core.settings.api.LookupValueDto;
import com.shreenidhi.microfin.ledger.LedgerRepositorySet;
import com.shreenidhi.microfin.ledger.domain.AllocationKind;
import com.shreenidhi.microfin.ledger.domain.ChargeType;
import com.shreenidhi.microfin.ledger.domain.ForeclosureBase;
import com.shreenidhi.microfin.ledger.domain.InstallmentStatus;
import com.shreenidhi.microfin.ledger.domain.JournalEntryBase;
import com.shreenidhi.microfin.ledger.domain.JournalEntryType;
import com.shreenidhi.microfin.ledger.domain.LoanAccountBase;
import com.shreenidhi.microfin.ledger.domain.LoanAllocationBase;
import com.shreenidhi.microfin.ledger.domain.LoanChargeBase;
import com.shreenidhi.microfin.ledger.domain.LoanInstallmentBase;
import com.shreenidhi.microfin.ledger.domain.LoanReceiptBase;
import com.shreenidhi.microfin.ledger.domain.PaymentMode;
import com.shreenidhi.microfin.ledger.domain.ReceiptStatus;
import com.shreenidhi.microfin.ledger.posting.api.ReceiptResponse;
import com.shreenidhi.microfin.ledger.posting.api.ReceiptResponse.AllocationItem;
import com.shreenidhi.microfin.ledger.posting.api.ReceiptResponse.ReversalOptions;
import com.shreenidhi.microfin.ledger.posting.api.ReceiptSummary;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** Shared helpers for dues computation, scope checks, and receipt response assembly. */
public final class PostingSupport {

    private PostingSupport() {
    }

    public static ScopeFilter resolveScope(CurrentUser user, String permissionCode) {
        DataScope scope = user.scopeOf(permissionCode)
            .orElseThrow(() -> new ForbiddenException("Missing permission: " + permissionCode));
        return new ScopeFilter(permissionCode, scope, user.userId(), user.branchIds());
    }

    public static void assertLoanInScope(
        ScopeFilter scope,
        LoanType loanType,
        LoanAccountBase loan,
        LocalDate on,
        LoanOwnership loanOwnership
    ) {
        assertLoanInScope(scope, loanType, loan, on, loanOwnership, "Loan", loan.getId());
    }

    public static void assertLoanInScope(
        ScopeFilter scope,
        LoanType loanType,
        LoanAccountBase loan,
        LocalDate on,
        LoanOwnership loanOwnership,
        String notFoundEntity,
        Object notFoundIdentifier
    ) {
        if (scope.isAll()) {
            return;
        }
        if (scope.isBranch()) {
            if (!scope.allowsBranch(loan.getBranchId())) {
                throw new NotFoundException(notFoundEntity, notFoundIdentifier);
            }
            return;
        }
        if (!loanOwnership.holds(loanType, loan.getId(), scope.userId(), on)) {
            throw new NotFoundException(notFoundEntity, notFoundIdentifier);
        }
    }

    public static List<ChargeBalance> loadOpenCharges(LedgerRepositorySet repos, Long loanId) {
        List<? extends LoanChargeBase> positiveCharges = repos.charges()
            .findByLoanIdAndAmountGreaterThanOrderByChargedOnAscIdAsc(loanId, BigDecimal.ZERO);
        if (positiveCharges.isEmpty()) {
            return List.of();
        }
        Set<Long> reversedIds = new HashSet<>(repos.charges().findReversedChargeIds(loanId));
        List<LoanChargeBase> activeCharges = new ArrayList<>();
        List<Long> activeIds = new ArrayList<>();
        for (LoanChargeBase charge : positiveCharges) {
            if (!reversedIds.contains(charge.getId())) {
                activeCharges.add(charge);
                activeIds.add(charge.getId());
            }
        }
        if (activeCharges.isEmpty()) {
            return List.of();
        }
        Map<Long, BigDecimal> paidByCharge = new HashMap<>();
        for (LoanAllocationBase alloc : repos.allocations().findByChargeIdIn(activeIds)) {
            if (alloc.getChargeId() != null) {
                paidByCharge.merge(alloc.getChargeId(), Money.scale(alloc.getAmount()), BigDecimal::add);
            }
        }
        BigDecimal zero = Money.scale(BigDecimal.ZERO);
        List<ChargeBalance> result = new ArrayList<>();
        for (LoanChargeBase charge : activeCharges) {
            BigDecimal amount = Money.scale(charge.getAmount());
            BigDecimal paid = Money.scale(paidByCharge.getOrDefault(charge.getId(), zero));
            BigDecimal balance = Money.scale(amount.subtract(paid));
            if (balance.compareTo(zero) > 0) {
                result.add(new ChargeBalance(
                    charge.getId(),
                    charge.getChargeType(),
                    charge.getChargedOn(),
                    amount,
                    paid,
                    balance));
            }
        }
        return List.copyOf(result);
    }

    public static Map<Long, List<ChargeBalance>> loadOpenChargesByLoan(
        LedgerRepositorySet repos,
        Collection<Long> loanIds
    ) {
        if (loanIds == null || loanIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, List<ChargeBalance>> grouped = new LinkedHashMap<>();
        for (Long loanId : loanIds) {
            if (loanId != null) {
                grouped.putIfAbsent(loanId, new ArrayList<>());
            }
        }
        if (grouped.isEmpty()) {
            return Map.of();
        }
        Set<Long> uniqueIds = grouped.keySet();
        List<? extends LoanChargeBase> positiveCharges = repos.charges()
            .findByLoanIdInAndAmountGreaterThanOrderByLoanIdAscChargedOnAscIdAsc(uniqueIds, BigDecimal.ZERO);
        if (positiveCharges.isEmpty()) {
            return unmodifiableChargeMap(grouped);
        }
        Set<Long> reversedIds = new HashSet<>(repos.charges().findReversedChargeIdsByLoanIdIn(uniqueIds));
        List<LoanChargeBase> activeCharges = new ArrayList<>();
        List<Long> activeIds = new ArrayList<>();
        for (LoanChargeBase charge : positiveCharges) {
            if (!reversedIds.contains(charge.getId())) {
                activeCharges.add(charge);
                activeIds.add(charge.getId());
            }
        }
        if (activeCharges.isEmpty()) {
            return unmodifiableChargeMap(grouped);
        }
        Map<Long, BigDecimal> paidByCharge = new HashMap<>();
        for (LoanAllocationBase alloc : repos.allocations().findByChargeIdIn(activeIds)) {
            if (alloc.getChargeId() != null) {
                paidByCharge.merge(alloc.getChargeId(), Money.scale(alloc.getAmount()), BigDecimal::add);
            }
        }
        BigDecimal zero = Money.scale(BigDecimal.ZERO);
        for (LoanChargeBase charge : activeCharges) {
            BigDecimal amount = Money.scale(charge.getAmount());
            BigDecimal paid = Money.scale(paidByCharge.getOrDefault(charge.getId(), zero));
            BigDecimal balance = Money.scale(amount.subtract(paid));
            if (balance.compareTo(zero) > 0) {
                grouped.computeIfAbsent(charge.getLoanId(), ignored -> new ArrayList<>())
                    .add(new ChargeBalance(
                        charge.getId(),
                        charge.getChargeType(),
                        charge.getChargedOn(),
                        amount,
                        paid,
                        balance));
            }
        }
        return unmodifiableChargeMap(grouped);
    }

    private static Map<Long, List<ChargeBalance>> unmodifiableChargeMap(Map<Long, List<ChargeBalance>> source) {
        Map<Long, List<ChargeBalance>> out = new LinkedHashMap<>(source.size());
        for (Map.Entry<Long, List<ChargeBalance>> entry : source.entrySet()) {
            out.put(entry.getKey(), List.copyOf(entry.getValue()));
        }
        return Map.copyOf(out);
    }

    public static Dues computeCurrentDues(LedgerRepositorySet repos, Long loanId, LocalDate asOf) {
        List<? extends LoanInstallmentBase> openInstallments = repos.installments()
            .findByLoanIdAndStatusNotOrderBySeqNo(loanId, InstallmentStatus.PAID);
        List<ChargeBalance> openCharges = loadOpenCharges(repos, loanId);
        return DuesCalculator.compute(openInstallments, openCharges, asOf);
    }

    public static Map<String, String> paymentModeLabels(LookupService lookupService) {
        try {
            return lookupService.values("PAYMENT_MODE", true).stream()
                .collect(Collectors.toMap(LookupValueDto::code, LookupValueDto::label, (a, b) -> a));
        } catch (NotFoundException ex) {
            return Map.of();
        }
    }

    static String modeLabel(Map<String, String> labels, PaymentMode mode) {
        return labels.getOrDefault(mode.name(), mode.name());
    }

    public static ReceiptSummary buildReceiptSummary(
        LoanReceiptBase receipt,
        List<? extends LoanAllocationBase> allocations,
        boolean reversed,
        Map<Long, String> staffNames,
        Map<String, String> modeLabels
    ) {
        BigDecimal zero = Money.scale(BigDecimal.ZERO);
        Map<String, BigDecimal> sums = new HashMap<>();
        if (allocations != null) {
            for (LoanAllocationBase alloc : allocations) {
                sums.merge(alloc.getKind().name(), Money.scale(alloc.getAmount()), BigDecimal::add);
            }
        }
        ReceiptStatus status = reversed ? ReceiptStatus.REVERSED : receipt.getStatus();
        return new ReceiptSummary(
            receipt.getId(),
            receipt.getReceiptNumber(),
            receipt.getReceiptDate(),
            receipt.getRecordedAt(),
            Money.scale(receipt.getAmount()),
            receipt.getMode(),
            modeLabel(modeLabels, receipt.getMode()),
            receipt.getReference(),
            receipt.isEmiOnly(),
            status,
            receipt.getCollectedBy(),
            staffNames.getOrDefault(receipt.getCollectedBy(), ""),
            receipt.getRecordedBy(),
            staffNames.getOrDefault(receipt.getRecordedBy(), ""),
            Money.scale(sums.getOrDefault("PENALTY", zero)),
            Money.scale(sums.getOrDefault("FEE", zero)),
            Money.scale(sums.getOrDefault("INTEREST", zero)),
            Money.scale(sums.getOrDefault("PRINCIPAL", zero)),
            receipt.getReversesReceiptId() != null
        );
    }

    public static List<AllocationItem> toAllocationItems(
        List<? extends LoanAllocationBase> allocations,
        Map<Long, ? extends LoanInstallmentBase> installmentsById,
        Map<Long, ? extends LoanChargeBase> chargesById
    ) {
        if (allocations == null || allocations.isEmpty()) {
            return List.of();
        }
        List<AllocationItem> items = new ArrayList<>(allocations.size());
        for (LoanAllocationBase alloc : allocations) {
            Integer seq = null;
            LocalDate dueDate = null;
            ChargeType chargeType = null;
            if (alloc.getInstallmentId() != null) {
                LoanInstallmentBase inst = installmentsById.get(alloc.getInstallmentId());
                if (inst != null) {
                    seq = inst.getSeqNo();
                    dueDate = inst.getDueDate();
                }
            }
            if (alloc.getChargeId() != null) {
                LoanChargeBase charge = chargesById.get(alloc.getChargeId());
                if (charge != null) {
                    chargeType = charge.getChargeType();
                }
            }
            items.add(new AllocationItem(
                alloc.getKind(), seq, dueDate, chargeType, Money.scale(alloc.getAmount())));
        }
        return items;
    }

    static ReceiptResponse buildReceiptResponse(
        LoanType loanType,
        LedgerRepositorySet repos,
        LoanAccountBase loan,
        LoanReceiptBase receipt,
        List<? extends LoanAllocationBase> allocations,
        Long journalEntryId,
        boolean replayed,
        ReversalOptions reversalOptions,
        StaffReadService staffReadService,
        BranchReadService branchReadService,
        BorrowerNamePort borrowerNamePort,
        LookupService lookupService
    ) {
        BigDecimal zero = Money.scale(BigDecimal.ZERO);
        BigDecimal penaltyApplied = zero;
        BigDecimal feeApplied = zero;
        BigDecimal interestApplied = zero;
        BigDecimal principalApplied = zero;

        Set<Long> installmentIds = new LinkedHashSet<>();
        Set<Long> chargeIds = new LinkedHashSet<>();
        for (LoanAllocationBase alloc : allocations) {
            BigDecimal amt = Money.scale(alloc.getAmount());
            switch (alloc.getKind()) {
                case PENALTY -> penaltyApplied = penaltyApplied.add(amt);
                case FEE -> feeApplied = feeApplied.add(amt);
                case INTEREST -> interestApplied = interestApplied.add(amt);
                case PRINCIPAL -> principalApplied = principalApplied.add(amt);
                case ADVANCE -> { }
            }
            if (alloc.getInstallmentId() != null) {
                installmentIds.add(alloc.getInstallmentId());
            }
            if (alloc.getChargeId() != null) {
                chargeIds.add(alloc.getChargeId());
            }
        }

        Map<Long, LoanInstallmentBase> instById = installmentIds.isEmpty()
            ? Map.of()
            : repos.installments().findAllById(installmentIds).stream()
                .collect(Collectors.toMap(LoanInstallmentBase::getId, i -> i));
        Map<Long, LoanChargeBase> chargeById = chargeIds.isEmpty()
            ? Map.of()
            : repos.charges().findAllById(chargeIds).stream()
                .collect(Collectors.toMap(LoanChargeBase::getId, c -> c));

        List<AllocationItem> items = toAllocationItems(allocations, instById, chargeById);

        Long resolvedJournalId = journalEntryId;
        if (resolvedJournalId == null) {
            JournalEntryType entryType = receipt.getReversesReceiptId() != null
                ? JournalEntryType.REVERSAL
                : JournalEntryType.RECEIPT;
            resolvedJournalId = repos.journalEntries()
                .findBySourceTableAndSourceIdAndEntryType("loan_receipt", receipt.getId(), entryType)
                .map(JournalEntryBase::getId)
                .orElse(null);
        }

        LoanReceiptBase reversedByReceipt = repos.receipts().findByReversesReceiptId(receipt.getId()).orElse(null);
        ReceiptStatus effectiveStatus = reversedByReceipt != null ? ReceiptStatus.REVERSED : receipt.getStatus();
        String reversesReceiptNumber = receipt.getReversesReceiptId() == null
            ? null
            : repos.receipts().findById(receipt.getReversesReceiptId())
                .map(LoanReceiptBase::getReceiptNumber)
                .orElse(null);

        Set<Long> staffIds = new HashSet<>();
        staffIds.add(receipt.getCollectedBy());
        staffIds.add(receipt.getRecordedBy());
        if (reversedByReceipt != null) {
            staffIds.add(reversedByReceipt.getRecordedBy());
        }
        Map<Long, String> staffNames = staffReadService.displayNames(staffIds);
        String branchName = branchReadService.nameOf(loan.getBranchId()).orElse("");
        String borrowerName = borrowerNamePort.nameOf(loanType, loan.getBorrowerId()).orElse(null);
        Map<String, String> modeLabels = paymentModeLabels(lookupService);

        BigDecimal outstandingAfter = Money.scale(receipt.getOutstandingAfter());
        BigDecimal instalmentDueAfter = Money.scale(receipt.getInstalmentDueAfter());
        BigDecimal chargesDueAfter = Money.scale(receipt.getChargesDueAfter());
        ReceiptResponse.ForeclosureInfo foreclosureInfo = repos.foreclosures() == null
            ? null
            : repos.foreclosures().findByReceiptId(receipt.getId())
                .map(f -> new ReceiptResponse.ForeclosureInfo(f.getId(), Money.scale(f.getRebateAmount())))
                .orElse(null);

        return new ReceiptResponse(
            receipt.getId(),
            receipt.getReceiptNumber(),
            loan.getId(),
            loan.getLoanNumber(),
            borrowerName,
            branchName,
            receipt.getReceiptDate(),
            receipt.getRecordedAt(),
            Money.scale(receipt.getAmount()),
            receipt.getMode(),
            modeLabel(modeLabels, receipt.getMode()),
            receipt.getReference(),
            receipt.isEmiOnly(),
            effectiveStatus,
            receipt.getCollectedBy(),
            staffNames.getOrDefault(receipt.getCollectedBy(), ""),
            receipt.getRecordedBy(),
            staffNames.getOrDefault(receipt.getRecordedBy(), ""),
            Money.scale(penaltyApplied),
            Money.scale(feeApplied),
            Money.scale(interestApplied),
            Money.scale(principalApplied),
            List.copyOf(items),
            outstandingAfter,
            instalmentDueAfter,
            chargesDueAfter,
            resolvedJournalId,
            replayed,
            receipt.getReversesReceiptId(),
            reversesReceiptNumber,
            receipt.getReversalReason(),
            reversedByReceipt != null ? reversedByReceipt.getId() : null,
            reversedByReceipt != null ? reversedByReceipt.getReceiptNumber() : null,
            reversedByReceipt != null ? reversedByReceipt.getReceiptDate() : null,
            reversedByReceipt != null ? reversedByReceipt.getReversalReason() : null,
            reversedByReceipt != null ? reversedByReceipt.getRecordedBy() : null,
            reversedByReceipt != null ? staffNames.getOrDefault(reversedByReceipt.getRecordedBy(), "") : null,
            reversalOptions,
            foreclosureInfo
        );
    }

    static String normalizeReference(String reference) {
        if (reference == null) {
            return null;
        }
        String trimmed = reference.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    static BigDecimal validateAmount(BigDecimal amount) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new PostingException("AMOUNT_INVALID", "Amount must be greater than zero");
        }
        if (amount.stripTrailingZeros().scale() > Money.SCALE) {
            throw new PostingException("AMOUNT_INVALID", "Amount can have at most two decimal places");
        }
        return Money.scale(amount);
    }

    static LocalDate resolveNextDueDate(List<InstalmentBalance> instalments, LocalDate asOf) {
        return instalments.stream()
            .filter(i -> !i.dueDate().isBefore(asOf))
            .map(InstalmentBalance::dueDate)
            .findFirst()
            .or(() -> instalments.stream().map(InstalmentBalance::dueDate).findFirst())
            .orElse(null);
    }

    static int countOverdueInstalments(List<InstalmentBalance> instalments, LocalDate asOf) {
        return (int) instalments.stream()
            .filter(i -> i.dueDate().isBefore(asOf))
            .count();
    }
}
