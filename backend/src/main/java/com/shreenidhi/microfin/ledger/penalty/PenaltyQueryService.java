package com.shreenidhi.microfin.ledger.penalty;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ForbiddenException;
import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.common.money.Money;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.security.ScopeFilter;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.identity.StaffReadService;
import com.shreenidhi.microfin.core.products.ProductCatalog;
import com.shreenidhi.microfin.core.products.ProductCatalog.PenaltyRuleView;
import com.shreenidhi.microfin.core.products.ProductCatalog.ProductTerms;
import com.shreenidhi.microfin.ledger.LedgerRepositorySet;
import com.shreenidhi.microfin.ledger.domain.ChargeType;
import com.shreenidhi.microfin.ledger.domain.LoanAccountBase;
import com.shreenidhi.microfin.ledger.domain.LoanChargeBase;
import com.shreenidhi.microfin.ledger.domain.LoanInstallmentBase;
import com.shreenidhi.microfin.ledger.penalty.api.PenaltyFilter;
import com.shreenidhi.microfin.ledger.penalty.api.PenaltyListResponse;
import com.shreenidhi.microfin.ledger.penalty.api.PenaltyRow;
import com.shreenidhi.microfin.ledger.penalty.api.PenaltyRow.WaiverInfo;
import com.shreenidhi.microfin.ledger.posting.BorrowerNamePort;
import com.shreenidhi.microfin.ledger.posting.LoanOwnership;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Read-only query service for loan penalty lists and per-role waive limits. */
@Service
@RequiredArgsConstructor
public class PenaltyQueryService {

    private final PenaltyRepositories penaltyRepositories;
    private final ProductCatalog productCatalog;
    private final StaffReadService staffReadService;
    private final BorrowerNamePort borrowerNamePort;
    private final LoanOwnership loanOwnership;
    private final Clock clock;

    @Transactional(readOnly = true)
    public PenaltyListResponse list(LoanType loanType, Long loanId, PenaltyFilter filter, CurrentUser user) {
        ScopeFilter viewScope = resolveScope(user, PenaltyPermissions.PENALTY_VIEW);
        LedgerRepositorySet repos = penaltyRepositories.forType(loanType);
        LoanAccountBase loan = repos.accounts().findById(loanId)
            .orElseThrow(() -> new NotFoundException("Loan", loanId));
        LocalDate today = AppTime.today(clock);
        assertLoanInScope(viewScope, loanType, loan, today);

        ProductTerms terms = productCatalog.termsOf(loan.getProductId());
        PenaltyRuleView rule = productCatalog.penaltyRuleOf(loan.getProductId());

        boolean canWaive = false;
        if (user.hasAction(PenaltyPermissions.PENALTY_WAIVE)) {
            ScopeFilter waiveScope = resolveScope(user, PenaltyPermissions.PENALTY_WAIVE);
            canWaive = isLoanInScope(waiveScope, loanType, loan, today);
        }
        BigDecimal waiveLimit = canWaive ? waiveLimitOf(loanType, user) : Money.scale(BigDecimal.ZERO);

        Map<Long, LoanInstallmentBase> instalmentsById = new HashMap<>();
        for (LoanInstallmentBase inst : repos.installments().findByLoanIdOrderBySeqNo(loanId)) {
            instalmentsById.put(inst.getId(), inst);
        }

        List<? extends LoanChargeBase> allCharges = repos.charges().findByLoanIdOrderByChargedOnAscIdAsc(loanId);
        Map<Long, BigDecimal> paidByCharge = penaltyRepositories.paidByCharge(loanType, loanId);

        Map<Long, List<LoanChargeBase>> waiversByPenalty = new HashMap<>();
        Set<Long> staffIds = new HashSet<>();
        for (LoanChargeBase c : allCharges) {
            if (c.getChargeType() == ChargeType.WAIVER && c.getReversesChargeId() != null) {
                waiversByPenalty.computeIfAbsent(c.getReversesChargeId(), k -> new ArrayList<>()).add(c);
                if (c.getApprovedBy() != null) {
                    staffIds.add(c.getApprovedBy());
                }
            }
        }
        Map<Long, String> staffNames = staffReadService.displayNames(staffIds);

        BigDecimal zero = Money.scale(BigDecimal.ZERO);
        Map<PenaltyFilter, Long> counts = new EnumMap<>(PenaltyFilter.class);
        for (PenaltyFilter f : PenaltyFilter.values()) {
            counts.put(f, 0L);
        }

        BigDecimal unpaidTotal = zero;
        BigDecimal totalCharged = zero;
        BigDecimal totalPaid = zero;
        BigDecimal totalWaived = zero;

        List<PenaltyRow> allRows = new ArrayList<>();
        for (LoanChargeBase c : allCharges) {
            if (c.getChargeType() != ChargeType.PENALTY) {
                continue;
            }
            BigDecimal amount = Money.scale(c.getAmount());
            BigDecimal paid = Money.scale(paidByCharge.getOrDefault(c.getId(), zero));
            List<LoanChargeBase> waivers = waiversByPenalty.getOrDefault(c.getId(), List.of());
            BigDecimal waived = Money.scale(waivers.stream()
                .map(w -> w.getAmount().abs())
                .reduce(BigDecimal.ZERO, BigDecimal::add));
            BigDecimal balance = Money.scale(amount.subtract(paid).subtract(waived).max(BigDecimal.ZERO));

            PenaltyFilter status = deriveStatus(waived, paid, balance);
            String statusLabel = statusLabel(status);
            boolean open = balance.compareTo(zero) > 0;
            boolean waivable = open && canWaive && (waiveLimit == null || balance.compareTo(waiveLimit) <= 0);

            totalCharged = Money.scale(totalCharged.add(amount));
            totalPaid = Money.scale(totalPaid.add(paid));
            totalWaived = Money.scale(totalWaived.add(waived));
            if (open) {
                unpaidTotal = Money.scale(unpaidTotal.add(balance));
            }
            counts.merge(PenaltyFilter.ALL, 1L, Long::sum);
            counts.merge(status, 1L, Long::sum);

            LoanInstallmentBase inst = c.getInstallmentId() == null ? null : instalmentsById.get(c.getInstallmentId());
            Integer seq = inst == null ? null : inst.getSeqNo();
            LocalDate dueDate = inst == null ? null : inst.getDueDate();
            Long dpd = dueDate == null ? null : PenaltyCalculator.dpd(dueDate, c.getChargedOn(), rule.graceDays());

            WaiverInfo waiverInfo = null;
            if (!waivers.isEmpty()) {
                LoanChargeBase lastWaiver = waivers.get(waivers.size() - 1);
                String approverName = lastWaiver.getApprovedBy() == null
                    ? null
                    : staffNames.get(lastWaiver.getApprovedBy());
                waiverInfo = new WaiverInfo(
                    lastWaiver.getId(),
                    Money.scale(lastWaiver.getAmount().abs()),
                    lastWaiver.getReason(),
                    lastWaiver.getApprovedBy(),
                    approverName,
                    lastWaiver.getChargedOn()
                );
            }

            allRows.add(new PenaltyRow(
                c.getId(),
                c.getInstallmentId(),
                seq,
                dueDate,
                c.getPeriodKey(),
                c.getChargedOn(),
                dpd,
                amount,
                paid,
                waived,
                balance,
                status,
                statusLabel,
                c.getReason(),
                waivable,
                waiverInfo
            ));
        }

        allRows.sort(Comparator
            .comparing((PenaltyRow r) -> r.balance().compareTo(zero) <= 0)
            .thenComparing(PenaltyQueryService::sortDate)
            .thenComparing(PenaltyRow::chargeId));

        PenaltyFilter effectiveFilter = filter == null ? PenaltyFilter.ALL : filter;
        List<PenaltyRow> filtered = effectiveFilter == PenaltyFilter.ALL
            ? allRows
            : allRows.stream().filter(r -> r.status() == effectiveFilter).toList();

        String borrowerName = borrowerNamePort.nameOf(loanType, loan.getBorrowerId()).orElse(null);
        return new PenaltyListResponse(
            loan.getId(),
            loan.getLoanNumber(),
            borrowerName,
            loan.getStatus(),
            terms.name(),
            effectiveFilter,
            counts,
            unpaidTotal,
            totalCharged,
            totalPaid,
            totalWaived,
            canWaive,
            canWaive ? waiveLimit : null,
            rule.ruleType(),
            filtered
        );
    }

    /**
     * Largest {@code penalty_waive_limit} across the caller's active roles holding {@code penalty.waive}
     * in {@code loanType}; {@code null} means unlimited; {@code 0.00} means no role grants it.
     */
    @Transactional(readOnly = true)
    public BigDecimal waiveLimitOf(LoanType loanType, CurrentUser user) {
        List<BigDecimal> limits = staffReadService.penaltyWaiveLimitsFor(
            user.userId(), loanType, PenaltyPermissions.PENALTY_WAIVE);
        if (limits.isEmpty()) {
            return Money.scale(BigDecimal.ZERO);
        }
        BigDecimal max = Money.scale(BigDecimal.ZERO);
        for (BigDecimal limit : limits) {
            if (limit == null) {
                return null;
            }
            BigDecimal scaled = Money.scale(limit);
            if (scaled.compareTo(max) > 0) {
                max = scaled;
            }
        }
        return max;
    }

    public BigDecimal waiveLimitOf(CurrentUser user) {
        return waiveLimitOf(user.loanType(), user);
    }

    ScopeFilter resolveScope(CurrentUser user, String permissionCode) {
        DataScope scope = user.scopeOf(permissionCode)
            .orElseThrow(() -> new ForbiddenException("Missing permission: " + permissionCode));
        return new ScopeFilter(permissionCode, scope, user.userId(), user.branchIds());
    }

    void assertLoanInScope(ScopeFilter scope, LoanType loanType, LoanAccountBase loan, LocalDate on) {
        if (!isLoanInScope(scope, loanType, loan, on)) {
            throw new NotFoundException("Loan", loan.getId());
        }
    }

    boolean isLoanInScope(ScopeFilter scope, LoanType loanType, LoanAccountBase loan, LocalDate on) {
        if (scope.isAll()) {
            return true;
        }
        if (scope.isBranch()) {
            return scope.allowsBranch(loan.getBranchId());
        }
        return loanOwnership.holds(loanType, loan.getId(), scope.userId(), on);
    }

    private static PenaltyFilter deriveStatus(BigDecimal waived, BigDecimal paid, BigDecimal balance) {
        if (waived.compareTo(BigDecimal.ZERO) > 0) {
            return PenaltyFilter.WAIVED;
        }
        if (balance.compareTo(BigDecimal.ZERO) == 0) {
            return PenaltyFilter.PAID;
        }
        if (paid.compareTo(BigDecimal.ZERO) > 0) {
            return PenaltyFilter.PARTLY_PAID;
        }
        return PenaltyFilter.UNPAID;
    }

    private static String statusLabel(PenaltyFilter status) {
        return switch (status) {
            case UNPAID -> "Unpaid";
            case PARTLY_PAID -> "Partly paid";
            case PAID -> "Paid";
            case WAIVED -> "Waived";
            case ALL -> "All";
        };
    }

    private static LocalDate sortDate(PenaltyRow row) {
        if (row.dueDate() != null) {
            return row.dueDate();
        }
        if (row.periodKey() != null && row.periodKey().length() == 7) {
            return YearMonth.parse(row.periodKey()).atEndOfMonth();
        }
        return row.chargedOn();
    }
}
