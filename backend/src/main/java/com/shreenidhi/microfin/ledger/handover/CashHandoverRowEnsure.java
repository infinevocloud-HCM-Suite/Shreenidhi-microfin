package com.shreenidhi.microfin.ledger.handover;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.money.Money;
import com.shreenidhi.microfin.ledger.LedgerRepositories;
import com.shreenidhi.microfin.ledger.LedgerRepositorySet;
import com.shreenidhi.microfin.ledger.domain.CashHandoverBase;
import com.shreenidhi.microfin.ledger.domain.CashHandoverRepository;
import com.shreenidhi.microfin.ledger.domain.HandoverStatus;
import com.shreenidhi.microfin.ledger.domain.business.BusinessCashHandover;
import com.shreenidhi.microfin.ledger.domain.group.GroupCashHandover;
import java.math.BigDecimal;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Inserts an {@code OPEN} {@code cash_handover} row in an isolated {@code REQUIRES_NEW} transaction
 * so concurrent callers can catch duplicate-key {@code 1062} outside the proxy boundary without
 * poisoning the outer Hibernate session or incurring InnoDB gap-lock deadlocks on missing rows.
 */
@Component
@RequiredArgsConstructor
class CashHandoverRowEnsure {

    private final LedgerRepositories ledgerRepositories;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    @SuppressWarnings("unchecked")
    public void insertOpenRow(LoanType loanType, Long agentUserId, Long branchId, LocalDate handoverDate) {
        LedgerRepositorySet repos = ledgerRepositories.forType(loanType);
        CashHandoverRepository<CashHandoverBase> repo =
            (CashHandoverRepository<CashHandoverBase>) repos.handovers();

        CashHandoverBase row = switch (loanType) {
            case BUSINESS -> new BusinessCashHandover();
            case GROUP -> new GroupCashHandover();
        };
        row.setAgentUserId(agentUserId);
        row.setBranchId(branchId);
        row.setHandoverDate(handoverDate);
        row.setOpeningBalance(Money.scale(BigDecimal.ZERO));
        row.setCashCollected(Money.scale(BigDecimal.ZERO));
        row.setCashHanded(Money.scale(BigDecimal.ZERO));
        row.setShortfall(Money.scale(BigDecimal.ZERO));
        row.setStatus(HandoverStatus.OPEN);
        repo.saveAndFlush(row);
    }
}
