package com.shreenidhi.microfin.ledger.handover;

import com.shreenidhi.microfin.common.error.ForbiddenException;
import com.shreenidhi.microfin.common.money.Money;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.security.ScopeFilter;
import com.shreenidhi.microfin.ledger.LedgerRepositorySet;
import com.shreenidhi.microfin.ledger.domain.CashHandoverBase;
import com.shreenidhi.microfin.ledger.domain.HandoverStatus;
import com.shreenidhi.microfin.ledger.domain.LoanAccountBase;
import com.shreenidhi.microfin.ledger.domain.LoanReceiptBase;
import com.shreenidhi.microfin.ledger.domain.PaymentMode;
import com.shreenidhi.microfin.ledger.handover.api.CashReceiptItem;
import com.shreenidhi.microfin.ledger.handover.api.HandoverRow;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** Shared helpers for scope resolution, DTO mapping, and CASH receipt lists in {@code ledger.handover}. */
final class CashHandoverSupport {

    private CashHandoverSupport() {
    }

    static ScopeFilter resolveScope(CurrentUser user, String permissionCode) {
        DataScope scope = user.scopeOf(permissionCode)
            .orElseThrow(() -> new ForbiddenException("Missing permission: " + permissionCode));
        return new ScopeFilter(permissionCode, scope, user.userId(), user.branchIds());
    }

    static HandoverRow toHandoverRow(
        CashHandoverBase row,
        LocalDate today,
        BigDecimal liveOpening,
        BigDecimal liveCollected,
        Map<Long, String> staffNames,
        Map<Long, String> branchNames
    ) {
        boolean useLive = row.getStatus() == HandoverStatus.OPEN
            && liveOpening != null
            && liveCollected != null;
        BigDecimal opening = useLive ? Money.scale(liveOpening) : Money.scale(row.getOpeningBalance());
        BigDecimal collected = useLive ? Money.scale(liveCollected) : Money.scale(row.getCashCollected());
        BigDecimal expected = Money.scale(opening.add(collected));
        BigDecimal declared = row.getDeclaredAmount() == null ? null : Money.scale(row.getDeclaredAmount());
        BigDecimal handed = Money.scale(row.getCashHanded());
        BigDecimal shortfall = Money.scale(row.getShortfall());
        boolean lapsed = row.getStatus() == HandoverStatus.OPEN && row.getHandoverDate().isBefore(today);

        return new HandoverRow(
            row.getId(),
            row.getHandoverDate(),
            row.getAgentUserId(),
            staffNames.getOrDefault(row.getAgentUserId(), ""),
            row.getBranchId(),
            branchNames.getOrDefault(row.getBranchId(), ""),
            opening,
            collected,
            expected,
            declared,
            row.getDeclaredAt(),
            handed,
            shortfall,
            row.getStatus(),
            row.getReceivedBy(),
            row.getReceivedBy() == null ? null : staffNames.getOrDefault(row.getReceivedBy(), ""),
            row.getReceivedAt(),
            row.getRemarks(),
            lapsed
        );
    }

    static List<CashReceiptItem> loadCashReceipts(LedgerRepositorySet repos, Long agentUserId, LocalDate date) {
        List<? extends LoanReceiptBase> receipts = repos.receipts()
            .findByCollectedByAndReceiptDateAndModeOrderByRecordedAtAscIdAsc(agentUserId, date, PaymentMode.CASH);
        if (receipts.isEmpty()) {
            return List.of();
        }
        Set<Long> loanIds = receipts.stream()
            .map(LoanReceiptBase::getLoanId)
            .collect(Collectors.toSet());
        Map<Long, String> loanNumbers = repos.accounts().findAllById(loanIds).stream()
            .collect(Collectors.toMap(LoanAccountBase::getId, LoanAccountBase::getLoanNumber, (a, b) -> a));

        return receipts.stream()
            .map(r -> {
                BigDecimal amt = Money.scale(r.getAmount());
                if (r.getReversesReceiptId() != null) {
                    amt = Money.scale(amt.abs().negate());
                }
                return new CashReceiptItem(
                    r.getId(),
                    r.getReceiptNumber(),
                    loanNumbers.getOrDefault(r.getLoanId(), ""),
                    amt,
                    r.getRecordedAt()
                );
            })
            .toList();
    }
}
