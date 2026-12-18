package com.shreenidhi.microfin.ledger.reversal;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.common.money.Money;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.security.ScopeFilter;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.identity.StaffReadService;
import com.shreenidhi.microfin.core.masters.BranchReadService;
import com.shreenidhi.microfin.ledger.LedgerRepositories;
import com.shreenidhi.microfin.ledger.LedgerRepositorySet;
import com.shreenidhi.microfin.ledger.domain.ChargeType;
import com.shreenidhi.microfin.ledger.domain.LoanAccountBase;
import com.shreenidhi.microfin.ledger.domain.LoanAllocationBase;
import com.shreenidhi.microfin.ledger.domain.LoanChargeBase;
import com.shreenidhi.microfin.ledger.domain.LoanInstallmentBase;
import com.shreenidhi.microfin.ledger.domain.LoanReceiptBase;
import com.shreenidhi.microfin.ledger.domain.PaymentMode;
import com.shreenidhi.microfin.ledger.domain.ReversalKind;
import com.shreenidhi.microfin.ledger.domain.ReversalRequestBase;
import com.shreenidhi.microfin.ledger.domain.ReversalStatus;
import com.shreenidhi.microfin.ledger.posting.LoanOwnership;
import com.shreenidhi.microfin.ledger.posting.PostingSupport;
import com.shreenidhi.microfin.ledger.posting.ReversalOptionsProvider;
import com.shreenidhi.microfin.ledger.posting.api.ReceiptResponse.AllocationItem;
import com.shreenidhi.microfin.ledger.posting.api.ReceiptResponse.ReversalOptions;
import com.shreenidhi.microfin.ledger.reversal.api.ReversalDetail;
import com.shreenidhi.microfin.ledger.reversal.api.ReversalRow;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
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

/** Read-only queries and UI option evaluation for receipt reversal requests (T-38 §6). */
@Service
@RequiredArgsConstructor
public class ReversalQueryService implements ReversalOptionsProvider {

    private final LedgerRepositories ledgerRepositories;
    private final StaffReadService staffReadService;
    private final BranchReadService branchReadService;
    private final LoanOwnership loanOwnership;
    private final ReversalSettings reversalSettings;
    private final Clock clock;

    @Transactional(readOnly = true)
    public Page<ReversalRow> list(ReversalStatus status, Pageable pageable, CurrentUser user) {
        Objects.requireNonNull(user, "user must not be null");
        LoanType loanType = requireWorkspace(user);
        LedgerRepositorySet repos = ledgerRepositories.forType(loanType);

        ScopeFilter scope = PostingSupport.resolveScope(user, ReversalPermissions.COLLECTION_REVERSAL_VIEW);
        ReversalStatus effectiveStatus = status == null ? ReversalStatus.PENDING : status;

        Sort sort = effectiveStatus == ReversalStatus.PENDING
            ? Sort.by(Sort.Order.asc("requestedAt"), Sort.Order.asc("id"))
            : Sort.by(Sort.Order.desc("requestedAt"), Sort.Order.desc("id"));
        Pageable sorted = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), sort);

        Collection<Long> branchIds = null;
        Long requestedBy = null;
        if (scope.isBranch()) {
            if (scope.branchIds().isEmpty()) {
                return Page.empty(sorted);
            }
            branchIds = scope.branchIds();
        } else if (scope.isOwn()) {
            requestedBy = scope.userId();
        }

        Page<? extends ReversalRequestBase> page =
            repos.reversalRequests().search(effectiveStatus, branchIds, requestedBy, sorted);
        if (page.isEmpty()) {
            return page.map(r -> null);
        }

        List<? extends ReversalRequestBase> items = page.getContent();
        Set<Long> loanIds = new HashSet<>();
        Set<Long> receiptIds = new HashSet<>();
        Set<Long> chargeIds = new HashSet<>();
        Set<Long> staffIds = new HashSet<>();
        for (ReversalRequestBase r : items) {
            loanIds.add(r.getLoanId());
            receiptIds.add(r.getReceiptId());
            if (r.getReversalReceiptId() != null) {
                receiptIds.add(r.getReversalReceiptId());
            }
            if (r.getBounceChargeId() != null) {
                chargeIds.add(r.getBounceChargeId());
            }
            staffIds.add(r.getRequestedBy());
            if (r.getDecidedBy() != null) {
                staffIds.add(r.getDecidedBy());
            }
        }

        Map<Long, LoanAccountBase> loans = repos.accounts().findAllById(loanIds).stream()
            .collect(Collectors.toMap(LoanAccountBase::getId, l -> l));
        Map<Long, LoanReceiptBase> receipts = repos.receipts().findAllById(receiptIds).stream()
            .collect(Collectors.toMap(LoanReceiptBase::getId, r -> r));
        Map<Long, LoanChargeBase> charges = chargeIds.isEmpty()
            ? Map.of()
            : repos.charges().findAllById(chargeIds).stream()
                .collect(Collectors.toMap(LoanChargeBase::getId, c -> c));
        Map<Long, String> staffNames = staffReadService.displayNames(staffIds);
        Set<Long> loanBranchIds = loans.values().stream()
            .map(LoanAccountBase::getBranchId)
            .filter(Objects::nonNull)
            .collect(Collectors.toSet());
        Map<Long, String> branchNames = loanBranchIds.isEmpty() ? Map.of() : branchReadService.namesOf(loanBranchIds);
        LocalDate today = AppTime.today(clock);

        return page.map(req -> {
            LoanAccountBase loan = loans.get(req.getLoanId());
            LoanReceiptBase receipt = receipts.get(req.getReceiptId());
            LoanReceiptBase revReceipt = req.getReversalReceiptId() != null
                ? receipts.get(req.getReversalReceiptId()) : null;
            LoanChargeBase bounceCharge = req.getBounceChargeId() != null
                ? charges.get(req.getBounceChargeId()) : null;
            String branchName = loan != null ? branchNames.getOrDefault(loan.getBranchId(), "") : "";
            boolean approveInScope = isLoanInScope(
                user, ReversalPermissions.COLLECTION_REVERSAL_APPROVE, loanType, loan, today, loanOwnership);
            return toRow(req, loan, receipt, revReceipt, bounceCharge, branchName, staffNames, user, approveInScope);
        });
    }

    @Transactional(readOnly = true)
    public ReversalDetail get(Long id, CurrentUser user) {
        Objects.requireNonNull(user, "user must not be null");
        LoanType loanType = requireWorkspace(user);
        LedgerRepositorySet repos = ledgerRepositories.forType(loanType);

        ScopeFilter scope = PostingSupport.resolveScope(user, ReversalPermissions.COLLECTION_REVERSAL_VIEW);
        ReversalRequestBase req = repos.reversalRequests().findById(id)
            .orElseThrow(() -> new NotFoundException("ReversalRequest", id));
        LoanAccountBase loan = repos.accounts().findById(req.getLoanId())
            .orElseThrow(() -> new NotFoundException("ReversalRequest", id));
        if (scope.isBranch() && !scope.allowsBranch(loan.getBranchId())) {
            throw new NotFoundException("ReversalRequest", id);
        }
        if (scope.isOwn() && !Objects.equals(req.getRequestedBy(), scope.userId())) {
            throw new NotFoundException("ReversalRequest", id);
        }

        LoanReceiptBase receipt = repos.receipts().findById(req.getReceiptId())
            .orElseThrow(() -> new NotFoundException("ReversalRequest", id));
        LoanReceiptBase revReceipt = req.getReversalReceiptId() != null
            ? repos.receipts().findById(req.getReversalReceiptId()).orElse(null) : null;
        LoanChargeBase bounceCharge = req.getBounceChargeId() != null
            ? repos.charges().findById(req.getBounceChargeId()).orElse(null) : null;

        Set<Long> staffIds = new HashSet<>();
        staffIds.add(req.getRequestedBy());
        if (req.getDecidedBy() != null) {
            staffIds.add(req.getDecidedBy());
        }
        Map<Long, String> staffNames = staffReadService.displayNames(staffIds);
        String branchName = branchReadService.nameOf(loan.getBranchId()).orElse("");
        boolean approveInScope = isLoanInScope(
            user, ReversalPermissions.COLLECTION_REVERSAL_APPROVE, loanType, loan, AppTime.today(clock), loanOwnership);

        ReversalRow row = toRow(
            req, loan, receipt, revReceipt, bounceCharge, branchName, staffNames, user, approveInScope);
        List<AllocationItem> allocationItems = buildAllocationItems(repos, receipt.getId());
        BigDecimal bounceIfApproved = req.getKind() == ReversalKind.CHEQUE_BOUNCE
            ? Money.scale(reversalSettings.bounceCharge())
            : null;
        if (bounceIfApproved != null && bounceIfApproved.compareTo(BigDecimal.ZERO) <= 0) {
            bounceIfApproved = null;
        }

        return new ReversalDetail(
            row.id(), row.kind(), row.status(), row.loanId(), row.loanNumber(), row.branchName(),
            row.receiptId(), row.receiptNumber(), row.receiptDate(), row.amount(), row.mode(),
            row.reference(), row.reason(), row.requestedBy(), row.requestedByName(), row.requestedAt(),
            row.decidedBy(), row.decidedByName(), row.decidedAt(), row.decisionNote(),
            row.reversalReceiptId(), row.reversalReceiptNumber(), row.bounceCharge(),
            row.canDecide(), row.selfApproved(), row.canCancel(),
            allocationItems, bounceIfApproved
        );
    }

    @Override
    @Transactional(readOnly = true)
    public ReversalOptions optionsFor(
        LoanType loanType,
        LoanReceiptBase receipt,
        LoanAccountBase loan,
        CurrentUser user
    ) {
        LedgerRepositorySet repos = ledgerRepositories.forType(loanType);
        Long pendingId = repos.reversalRequests()
            .findFirstByReceiptIdAndStatus(receipt.getId(), ReversalStatus.PENDING)
            .map(ReversalRequestBase::getId)
            .orElse(null);

        LocalDate today = AppTime.today(clock);
        boolean inRequestScope = isLoanInScope(
            user, ReversalPermissions.COLLECTION_REVERSAL_REQUEST, loanType, loan, today, loanOwnership);
        if (!inRequestScope) {
            return new ReversalOptions(false, false, pendingId, null, null, null);
        }

        String correctionBlocked = ReversalGuards.blockedReason(
            receipt, loan, ReversalKind.CORRECTION, today, reversalSettings, repos);
        boolean canRequest = correctionBlocked == null;

        boolean canReportBounce = false;
        if (receipt.getMode() == PaymentMode.CHEQUE) {
            String bounceBlocked = ReversalGuards.blockedReason(
                receipt, loan, ReversalKind.CHEQUE_BOUNCE, today, reversalSettings, repos);
            canReportBounce = bounceBlocked == null;
        }

        long correctionWindow = reversalSettings.reversalWindowDays();
        LocalDate windowEndsOn = correctionWindow > 0 ? receipt.getReceiptDate().plusDays(correctionWindow) : null;
        LocalDate bounceWindowEndsOn = null;
        if (receipt.getMode() == PaymentMode.CHEQUE) {
            long bounceWindow = reversalSettings.bounceWindowDays();
            bounceWindowEndsOn = bounceWindow > 0 ? receipt.getReceiptDate().plusDays(bounceWindow) : null;
        }

        return new ReversalOptions(
            canRequest,
            canReportBounce,
            pendingId,
            correctionBlocked,
            windowEndsOn,
            bounceWindowEndsOn
        );
    }

    static boolean isLoanInScope(
        CurrentUser user,
        String permissionCode,
        LoanType loanType,
        LoanAccountBase loan,
        LocalDate on,
        LoanOwnership loanOwnership
    ) {
        if (user == null || loan == null) {
            return false;
        }
        return user.scopeOf(permissionCode)
            .map(scope -> switch (scope) {
                case ALL -> true;
                case BRANCH -> user.branchIds().contains(loan.getBranchId());
                case OWN -> loanOwnership.holds(loanType, loan.getId(), user.userId(), on);
            })
            .orElse(false);
    }

    static ReversalRow toRow(
        ReversalRequestBase req,
        LoanAccountBase loan,
        LoanReceiptBase receipt,
        LoanReceiptBase revReceipt,
        LoanChargeBase bounceCharge,
        String branchName,
        Map<Long, String> staffNames,
        CurrentUser user,
        boolean approveInScope
    ) {
        boolean isPending = req.getStatus() == ReversalStatus.PENDING;
        boolean isMaker = Objects.equals(req.getRequestedBy(), user.userId());
        boolean canDecide = isPending
            && approveInScope
            && user.hasAction(ReversalPermissions.COLLECTION_REVERSAL_APPROVE)
            && (!isMaker || isSelfApprovalAllowed(user));
        boolean selfApproved = req.getDecidedBy() != null
            && Objects.equals(req.getDecidedBy(), req.getRequestedBy());
        boolean canCancel = isPending
            && isMaker
            && user.hasAction(ReversalPermissions.COLLECTION_REVERSAL_REQUEST);

        return new ReversalRow(
            req.getId(),
            req.getKind(),
            req.getStatus(),
            req.getLoanId(),
            loan != null ? loan.getLoanNumber() : "",
            branchName,
            req.getReceiptId(),
            receipt != null ? receipt.getReceiptNumber() : "",
            receipt != null ? receipt.getReceiptDate() : null,
            receipt != null ? Money.scale(receipt.getAmount()) : null,
            receipt != null ? receipt.getMode() : null,
            receipt != null ? receipt.getReference() : null,
            req.getReason(),
            req.getRequestedBy(),
            staffNames.getOrDefault(req.getRequestedBy(), ""),
            req.getRequestedAt(),
            req.getDecidedBy(),
            req.getDecidedBy() != null ? staffNames.getOrDefault(req.getDecidedBy(), "") : null,
            req.getDecidedAt(),
            req.getDecisionNote(),
            req.getReversalReceiptId(),
            revReceipt != null ? revReceipt.getReceiptNumber() : null,
            bounceCharge != null ? Money.scale(bounceCharge.getAmount()) : null,
            canDecide,
            selfApproved,
            canCancel
        );
    }

    static boolean isSelfApprovalAllowed(CurrentUser user) {
        return user.scopeOf(ReversalPermissions.COLLECTION_REVERSAL_REQUEST)
            .filter(s -> s == DataScope.ALL).isPresent()
            && user.scopeOf(ReversalPermissions.COLLECTION_REVERSAL_APPROVE)
            .filter(s -> s == DataScope.ALL).isPresent();
    }

    private static List<AllocationItem> buildAllocationItems(LedgerRepositorySet repos, Long receiptId) {
        List<? extends LoanAllocationBase> allocations = repos.allocations().findByReceiptId(receiptId);
        Set<Long> instIds = new HashSet<>();
        Set<Long> chargeIds = new HashSet<>();
        for (LoanAllocationBase a : allocations) {
            if (a.getInstallmentId() != null) {
                instIds.add(a.getInstallmentId());
            }
            if (a.getChargeId() != null) {
                chargeIds.add(a.getChargeId());
            }
        }
        Map<Long, LoanInstallmentBase> instById = instIds.isEmpty()
            ? Map.of()
            : repos.installments().findAllById(instIds).stream()
                .collect(Collectors.toMap(LoanInstallmentBase::getId, i -> i));
        Map<Long, LoanChargeBase> chargeById = chargeIds.isEmpty()
            ? Map.of()
            : repos.charges().findAllById(chargeIds).stream()
                .collect(Collectors.toMap(LoanChargeBase::getId, c -> c));

        List<AllocationItem> items = new ArrayList<>(allocations.size());
        for (LoanAllocationBase a : allocations) {
            Integer seq = null;
            LocalDate dueDate = null;
            ChargeType chargeType = null;
            if (a.getInstallmentId() != null) {
                LoanInstallmentBase inst = instById.get(a.getInstallmentId());
                if (inst != null) {
                    seq = inst.getSeqNo();
                    dueDate = inst.getDueDate();
                }
            }
            if (a.getChargeId() != null) {
                LoanChargeBase charge = chargeById.get(a.getChargeId());
                if (charge != null) {
                    chargeType = charge.getChargeType();
                }
            }
            items.add(new AllocationItem(a.getKind(), seq, dueDate, chargeType, Money.scale(a.getAmount())));
        }
        return List.copyOf(items);
    }

    private static LoanType requireWorkspace(CurrentUser user) {
        if (user.loanType() == null) {
            throw new IllegalStateException("Workspace loanType is required");
        }
        return user.loanType();
    }
}
