package com.shreenidhi.microfin.ledger.accounts;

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
import com.shreenidhi.microfin.core.products.ProductCatalog.ProductTerms;
import com.shreenidhi.microfin.core.settings.LookupService;
import com.shreenidhi.microfin.ledger.LedgerRepositories;
import com.shreenidhi.microfin.ledger.LedgerRepositorySet;
import com.shreenidhi.microfin.ledger.LoanScopeGuard;
import com.shreenidhi.microfin.ledger.accounts.LoanAccountMetricsSupport.LiveMetrics;
import com.shreenidhi.microfin.ledger.accounts.api.LoanStatementResponse;
import com.shreenidhi.microfin.ledger.accounts.api.LoanStatementResponse.ChargeRow;
import com.shreenidhi.microfin.ledger.accounts.api.LoanStatementResponse.ScheduleAllocation;
import com.shreenidhi.microfin.ledger.accounts.api.LoanStatementResponse.ScheduleRow;
import com.shreenidhi.microfin.ledger.accounts.api.LoanStatementResponse.StatementReceiptItem;
import com.shreenidhi.microfin.ledger.accounts.api.LoanStatementResponse.Summary;
import com.shreenidhi.microfin.ledger.domain.ChargeType;
import com.shreenidhi.microfin.ledger.domain.ForeclosureBase;
import com.shreenidhi.microfin.ledger.domain.LoanAccountBase;
import com.shreenidhi.microfin.ledger.domain.LoanAllocationBase;
import com.shreenidhi.microfin.ledger.domain.LoanChargeBase;
import com.shreenidhi.microfin.ledger.domain.LoanInstallmentBase;
import com.shreenidhi.microfin.ledger.domain.LoanReceiptBase;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.domain.LoanStatusHistoryBase;
import com.shreenidhi.microfin.ledger.domain.ReceiptStatus;
import com.shreenidhi.microfin.ledger.posting.BorrowerNamePort;
import com.shreenidhi.microfin.ledger.posting.BorrowerNamePort.BorrowerSummary;
import com.shreenidhi.microfin.ledger.posting.Dues;
import com.shreenidhi.microfin.ledger.posting.LoanOwnership;
import com.shreenidhi.microfin.ledger.posting.LoanOwnership.LoanHolder;
import com.shreenidhi.microfin.ledger.posting.PostingSupport;
import com.shreenidhi.microfin.ledger.posting.api.ReceiptResponse;
import com.shreenidhi.microfin.ledger.posting.api.ReceiptSummary;
import com.shreenidhi.microfin.ledger.status.LoanStatusEvaluator;
import com.shreenidhi.microfin.ledger.status.api.StatusHistoryRow;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Read-only loan statement assembly with per-instalment allocations and linked charges (T-21 rule 7). */
@Service
@RequiredArgsConstructor
public class LoanStatementQueryService {

    private static final Comparator<ScheduleAllocation> ALLOCATION_ORDER =
        Comparator.comparing(ScheduleAllocation::receiptDate).thenComparing(ScheduleAllocation::receiptId);

    private final LedgerRepositories ledgerRepositories;
    private final LoanScopeGuard loanScopeGuard;
    private final ProductCatalog productCatalog;
    private final BorrowerNamePort borrowerNamePort;
    private final BranchReadService branchReadService;
    private final StaffReadService staffReadService;
    private final LoanOwnership loanOwnership;
    private final LookupService lookupService;
    private final Clock clock;

    @Transactional(readOnly = true)
    public LoanStatementResponse statement(CurrentUser user, Long loanId) {
        Objects.requireNonNull(user, "user must not be null");
        LoanType loanType = user.loanType();
        if (loanType == null) {
            throw new ForbiddenException("Active workspace is required");
        }
        ScopeFilter scope = loanScopeGuard.resolveScope(user, LoanAccountPermissions.LOAN_ACCOUNT_VIEW);
        LedgerRepositorySet repos = ledgerRepositories.forType(loanType);
        LoanAccountBase loan = repos.accounts().findById(loanId)
            .orElseThrow(() -> new NotFoundException("Loan", loanId));
        LocalDate today = AppTime.today(clock);
        loanScopeGuard.assertLoanInScope(scope, loanType, loan, today);

        List<? extends LoanInstallmentBase> installments = repos.installments().findByLoanIdOrderBySeqNo(loanId);
        List<? extends LoanChargeBase> charges = repos.charges().findByLoanIdOrderByChargedOnAscIdAsc(loanId);
        List<? extends LoanReceiptBase> receipts = repos.receipts().findByLoanIdOrderByReceiptDateDescIdDesc(loanId);
        List<? extends LoanStatusHistoryBase> historyRows = repos.statusHistory().findByLoanIdOrderByChangedAtDescIdDesc(loanId);

        List<Long> receiptIds = receipts.stream().map(LoanReceiptBase::getId).toList();
        List<? extends LoanAllocationBase> allocations = receiptIds.isEmpty()
            ? List.of()
            : repos.allocations().findByReceiptIdIn(receiptIds);
        Set<Long> reversedReceiptIds = receiptIds.isEmpty()
            ? Set.of()
            : new HashSet<>(repos.receipts().findReversedReceiptIds(receiptIds));

        Map<Long, ReceiptResponse.ForeclosureInfo> settlementByReceipt = Map.of();
        if (loan.getStatus() == LoanStatus.FORECLOSED && repos.foreclosures() != null) {
            settlementByReceipt = repos.foreclosures().findByLoanIdOrderByIdDesc(loanId).stream()
                .filter(f -> f.getReceiptId() != null)
                .collect(Collectors.toMap(
                    ForeclosureBase::getReceiptId,
                    f -> new ReceiptResponse.ForeclosureInfo(f.getId(), Money.scale(f.getRebateAmount())),
                    (a, b) -> a));
        }

        Set<Long> staffIds = new HashSet<>();
        for (LoanReceiptBase r : receipts) {
            staffIds.add(r.getCollectedBy());
            staffIds.add(r.getRecordedBy());
        }
        for (LoanChargeBase c : charges) {
            if (c.getApprovedBy() != null) {
                staffIds.add(c.getApprovedBy());
            }
        }
        for (LoanStatusHistoryBase h : historyRows) {
            staffIds.add(h.getChangedBy());
        }
        Map<Long, String> staffNames = staffReadService.displayNames(staffIds);
        Map<String, String> modeLabels = PostingSupport.paymentModeLabels(lookupService);

        BorrowerSummary borrower = borrowerNamePort.detailsOf(loanType, List.of(loan.getBorrowerId()))
            .get(loan.getBorrowerId());
        String branchName = branchReadService.nameOf(loan.getBranchId()).orElse("");
        String productName = productCatalog.productsFor(loanType).stream()
            .filter(p -> p.productId().equals(loan.getProductId()))
            .map(ProductTerms::name)
            .findFirst()
            .orElse("");
        LoanHolder holder = loanOwnership.holdersOf(loanType, List.of(loanId), today).get(loanId);

        return assembleResponse(
            loanType, repos, loan, installments, charges, receipts, allocations,
            reversedReceiptIds, settlementByReceipt, historyRows,
            staffNames, modeLabels, borrower, branchName, productName, holder, today);
    }

    static LoanStatementResponse assembleResponse(
        LoanType loanType,
        LedgerRepositorySet repos,
        LoanAccountBase loan,
        List<? extends LoanInstallmentBase> installments,
        List<? extends LoanChargeBase> charges,
        List<? extends LoanReceiptBase> receipts,
        List<? extends LoanAllocationBase> allocations,
        Set<Long> reversedReceiptIds,
        Map<Long, ReceiptResponse.ForeclosureInfo> settlementByReceipt,
        List<? extends LoanStatusHistoryBase> historyRows,
        Map<Long, String> staffNames,
        Map<String, String> modeLabels,
        BorrowerSummary borrower,
        String branchName,
        String productName,
        LoanHolder holder,
        LocalDate today
    ) {
        Dues dues = LoanStatusEvaluator.isOpen(loan.getStatus())
            ? PostingSupport.computeCurrentDues(repos, loan.getId(), today)
            : null;
        return assembleFromDues(
            loanType, loan, dues, installments, charges, receipts, allocations,
            reversedReceiptIds, settlementByReceipt, historyRows,
            staffNames, modeLabels, borrower, branchName, productName, holder, today);
    }

    static LoanStatementResponse assembleFromDues(
        LoanType loanType,
        LoanAccountBase loan,
        Dues dues,
        List<? extends LoanInstallmentBase> installments,
        List<? extends LoanChargeBase> charges,
        List<? extends LoanReceiptBase> receipts,
        List<? extends LoanAllocationBase> allocations,
        Set<Long> reversedReceiptIds,
        Map<Long, ReceiptResponse.ForeclosureInfo> settlementByReceipt,
        List<? extends LoanStatusHistoryBase> historyRows,
        Map<Long, String> staffNames,
        Map<String, String> modeLabels,
        BorrowerSummary borrower,
        String branchName,
        String productName,
        LoanHolder holder,
        LocalDate today
    ) {
        BigDecimal zero = Money.scale(BigDecimal.ZERO);

        Map<Long, LoanInstallmentBase> instById = installments.stream()
            .collect(Collectors.toMap(LoanInstallmentBase::getId, i -> i));
        Map<Long, LoanChargeBase> chargeById = charges.stream()
            .collect(Collectors.toMap(LoanChargeBase::getId, c -> c));
        Map<Long, LoanReceiptBase> receiptById = receipts.stream()
            .collect(Collectors.toMap(LoanReceiptBase::getId, r -> r));
        Map<Long, LoanReceiptBase> reversedByReceipt = new HashMap<>();
        for (LoanReceiptBase r : receipts) {
            if (r.getReversesReceiptId() != null) {
                reversedByReceipt.putIfAbsent(r.getReversesReceiptId(), r);
            }
        }

        Map<Long, List<LoanAllocationBase>> rawAllocsByReceipt = new HashMap<>();
        Map<Long, List<ScheduleAllocation>> allocsByInstallment = new HashMap<>();
        Map<Long, List<ScheduleAllocation>> allocsByCharge = new HashMap<>();
        Map<Long, BigDecimal> paidByCharge = new HashMap<>();

        for (LoanAllocationBase alloc : allocations) {
            rawAllocsByReceipt.computeIfAbsent(alloc.getReceiptId(), ignored -> new ArrayList<>()).add(alloc);
            LoanReceiptBase receipt = receiptById.get(alloc.getReceiptId());
            if (receipt == null) {
                continue;
            }
            BigDecimal amt = Money.scale(alloc.getAmount());
            ScheduleAllocation entry = new ScheduleAllocation(
                receipt.getId(),
                receipt.getReceiptNumber(),
                receipt.getReceiptDate(),
                alloc.getKind(),
                amt,
                reversedReceiptIds.contains(receipt.getId()));
            if (alloc.getChargeId() != null) {
                allocsByCharge.computeIfAbsent(alloc.getChargeId(), ignored -> new ArrayList<>()).add(entry);
                paidByCharge.merge(alloc.getChargeId(), amt, BigDecimal::add);
            } else if (alloc.getInstallmentId() != null) {
                allocsByInstallment.computeIfAbsent(alloc.getInstallmentId(), ignored -> new ArrayList<>()).add(entry);
            }
        }
        allocsByInstallment.values().forEach(list -> list.sort(ALLOCATION_ORDER));
        allocsByCharge.values().forEach(list -> list.sort(ALLOCATION_ORDER));

        Set<Long> reversedChargeIds = charges.stream()
            .map(LoanChargeBase::getReversesChargeId)
            .filter(Objects::nonNull)
            .collect(Collectors.toSet());

        List<ChargeRow> chargeRows = new ArrayList<>(charges.size());
        Map<Long, List<ChargeRow>> chargesByInstallment = new HashMap<>();
        for (LoanChargeBase charge : charges) {
            BigDecimal amount = Money.scale(charge.getAmount());
            BigDecimal paidAmount = Money.scale(paidByCharge.getOrDefault(charge.getId(), zero));
            boolean isCredit = isCreditCharge(charge.getChargeType());
            boolean waived = reversedChargeIds.contains(charge.getId());
            BigDecimal balance = (isCredit || waived)
                ? zero
                : Money.scale(amount.subtract(paidAmount).max(zero));
            String derived = deriveChargeStatus(loan.getStatus(), isCredit, waived, paidAmount, balance);
            LoanInstallmentBase linkedInst = charge.getInstallmentId() != null
                ? instById.get(charge.getInstallmentId())
                : null;
            List<ScheduleAllocation> rowAllocs = List.copyOf(
                allocsByCharge.getOrDefault(charge.getId(), List.of()));
            ChargeRow chargeRow = new ChargeRow(
                charge.getId(),
                charge.getChargeType(),
                charge.getChargedOn(),
                charge.getInstallmentId(),
                linkedInst != null ? linkedInst.getSeqNo() : null,
                charge.getPeriodKey(),
                amount,
                paidAmount,
                balance,
                derived,
                charge.getReason(),
                charge.getApprovedBy() != null ? staffNames.get(charge.getApprovedBy()) : null,
                charge.getReversesChargeId(),
                rowAllocs);
            chargeRows.add(chargeRow);
            if (charge.getInstallmentId() != null) {
                chargesByInstallment.computeIfAbsent(charge.getInstallmentId(), ignored -> new ArrayList<>()).add(chargeRow);
            }
        }

        BigDecimal instalmentPaidTotal = zero;
        List<ScheduleRow> scheduleRows = new ArrayList<>(installments.size());
        for (LoanInstallmentBase inst : installments) {
            BigDecimal due = Money.scale(inst.getAmountDue());
            BigDecimal paid = Money.scale(inst.getPaidAmount());
            instalmentPaidTotal = instalmentPaidTotal.add(paid);
            BigDecimal balance = Money.scale(due.subtract(paid));
            String derived = deriveInstallmentStatus(loan.getStatus(), inst.getDueDate(), paid, balance, today);
            scheduleRows.add(new ScheduleRow(
                inst.getId(),
                inst.getSeqNo(),
                inst.getDueDate(),
                Money.scale(inst.getPrincipalDue()),
                Money.scale(inst.getInterestDue()),
                due,
                paid,
                balance,
                inst.getStatus(),
                derived,
                inst.getPaidOn(),
                List.copyOf(allocsByInstallment.getOrDefault(inst.getId(), List.of())),
                List.copyOf(chargesByInstallment.getOrDefault(inst.getId(), List.of()))));
        }

        BigDecimal totalCollected = zero;
        List<StatementReceiptItem> receiptItems = new ArrayList<>(receipts.size());
        for (LoanReceiptBase receipt : receipts) {
            if (receipt.getStatus() == ReceiptStatus.POSTED) {
                totalCollected = totalCollected.add(Money.scale(receipt.getAmount()));
            }
            List<? extends LoanAllocationBase> receiptAllocs =
                rawAllocsByReceipt.getOrDefault(receipt.getId(), List.of());
            ReceiptSummary summary = PostingSupport.buildReceiptSummary(
                receipt,
                receiptAllocs,
                reversedReceiptIds.contains(receipt.getId()),
                staffNames,
                modeLabels);
            BigDecimal outstandingAfter = receipt.getMigratedFrom() != null
                ? null
                : Money.scale(receipt.getOutstandingAfter());
            String reversesNum = receipt.getReversesReceiptId() == null
                ? null
                : receiptById.get(receipt.getReversesReceiptId()) != null
                    ? receiptById.get(receipt.getReversesReceiptId()).getReceiptNumber()
                    : null;
            LoanReceiptBase reversedBy = reversedByReceipt.get(receipt.getId());
            String reversedByNum = reversedBy != null ? reversedBy.getReceiptNumber() : null;
            List<ReceiptResponse.AllocationItem> items = PostingSupport.toAllocationItems(
                receiptAllocs, instById, chargeById);
            receiptItems.add(new StatementReceiptItem(
                summary,
                outstandingAfter,
                reversesNum,
                reversedByNum,
                receipt.getReversalReason(),
                settlementByReceipt.get(receipt.getId()),
                items));
        }

        LiveMetrics metrics = LoanAccountMetricsSupport.computeFromDues(
            loan, dues, charges, paidByCharge, Money.scale(totalCollected), today);

        Summary summary = new Summary(
            loan.getId(),
            loan.getLoanNumber(),
            loanType,
            loan.getBranchId(),
            branchName,
            loan.getProductId(),
            productName,
            loan.getBorrowerId(),
            borrower != null ? borrower.customerNumber() : null,
            borrower != null ? borrower.name() : null,
            borrower != null ? borrower.phone() : null,
            holder != null ? holder.agentUserId() : null,
            holder != null ? holder.agentName() : null,
            loan.getStatus(),
            loan.getStatusChangedAt(),
            loan.getDisbursedOn(),
            loan.getStartDate(),
            loan.getEndDate(),
            loan.getClosedOn(),
            loan.getTenureMonths(),
            loan.getRepaymentFrequency(),
            loan.getInterestRate(),
            loan.getRateBasis(),
            loan.getInterestMethod(),
            Money.scale(loan.getInstalmentAmount()),
            loan.getInstalmentCount(),
            metrics.dpd(),
            metrics.pastTenure(),
            Money.scale(loan.getPrincipal()),
            Money.scale(loan.getTotalInterest()),
            Money.scale(loan.getTotalReceivable()),
            Money.scale(instalmentPaidTotal),
            metrics.instalmentOutstanding(),
            metrics.overdueAmount(),
            metrics.notYetDueAmount(),
            metrics.dueTodayAmount(),
            metrics.penaltyCharged(),
            metrics.penaltyPaid(),
            metrics.penaltyWaived(),
            metrics.penaltyOutstanding(),
            metrics.bounceCharged(),
            metrics.bouncePaid(),
            metrics.bounceOutstanding(),
            metrics.feeCharged(),
            metrics.feePaid(),
            metrics.feeOutstanding(),
            metrics.chargesOutstanding(),
            metrics.totalCollected(),
            metrics.totalRebated(),
            metrics.totalWrittenOff(),
            metrics.totalOutstanding());

        List<StatusHistoryRow> history = historyRows.stream()
            .map(h -> new StatusHistoryRow(
                h.getFromStatus(),
                h.getToStatus(),
                h.getChangedAt(),
                staffNames.get(h.getChangedBy()),
                h.getReason()))
            .toList();

        return new LoanStatementResponse(summary, scheduleRows, receiptItems, chargeRows, history);
    }

    private static boolean isCreditCharge(ChargeType type) {
        return type == ChargeType.WAIVER || type == ChargeType.REBATE || type == ChargeType.WRITE_OFF;
    }

    private static String deriveChargeStatus(
        LoanStatus loanStatus,
        boolean isCredit,
        boolean waived,
        BigDecimal paidAmount,
        BigDecimal balance
    ) {
        BigDecimal zero = BigDecimal.ZERO;
        if (isCredit) {
            return "CREDIT";
        }
        if (waived) {
            return "WAIVED";
        }
        if (balance.compareTo(zero) == 0) {
            return "PAID";
        }
        if (loanStatus == LoanStatus.WRITTEN_OFF) {
            return "WRITTEN_OFF";
        }
        if (paidAmount.compareTo(zero) > 0) {
            return "PARTLY_PAID";
        }
        return "UNPAID";
    }

    private static String deriveInstallmentStatus(
        LoanStatus loanStatus,
        LocalDate dueDate,
        BigDecimal paidAmount,
        BigDecimal balance,
        LocalDate today
    ) {
        BigDecimal zero = BigDecimal.ZERO;
        if (balance.compareTo(zero) <= 0) {
            return "PAID";
        }
        if (loanStatus == LoanStatus.WRITTEN_OFF) {
            return "WRITTEN_OFF";
        }
        if (loanStatus == LoanStatus.FORECLOSED) {
            return "REBATED";
        }
        if (paidAmount.compareTo(zero) > 0) {
            return "PARTLY_PAID";
        }
        if (dueDate.isBefore(today)) {
            return "OVERDUE";
        }
        if (dueDate.isEqual(today)) {
            return "DUE";
        }
        return "PENDING";
    }
}
