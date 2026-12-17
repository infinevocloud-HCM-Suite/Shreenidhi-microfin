package com.shreenidhi.microfin.ledger.handover;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.money.Money;
import com.shreenidhi.microfin.core.accounts.ChartOfAccounts;
import com.shreenidhi.microfin.core.accounts.api.AccountCode;
import com.shreenidhi.microfin.ledger.LedgerRepositories;
import com.shreenidhi.microfin.ledger.domain.JournalLineRepository.AgentBalance;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Computes agent cash-in-hand balances directly from the general ledger journal (T-37 rules 1–3). */
@Service
@RequiredArgsConstructor
public class CashInHand {

    private final LedgerRepositories ledgerRepositories;
    private final ChartOfAccounts chartOfAccounts;

    @Transactional(readOnly = true)
    public BigDecimal inSchema(LoanType loanType, Long agentUserId, LocalDate asOf) {
        Objects.requireNonNull(loanType, "loanType must not be null");
        Objects.requireNonNull(agentUserId, "agentUserId must not be null");
        Objects.requireNonNull(asOf, "asOf must not be null");
        BigDecimal raw = ledgerRepositories.forType(loanType).journalLines()
            .cashInHand(cashInHandAccountId(), agentUserId, asOf);
        return raw == null ? Money.scale(BigDecimal.ZERO) : Money.scale(raw);
    }

    @Transactional(readOnly = true)
    public BigDecimal total(Long agentUserId, LocalDate asOf) {
        Objects.requireNonNull(agentUserId, "agentUserId must not be null");
        Objects.requireNonNull(asOf, "asOf must not be null");
        BigDecimal business = inSchema(LoanType.BUSINESS, agentUserId, asOf);
        BigDecimal group = inSchema(LoanType.GROUP, agentUserId, asOf);
        return Money.scale(business.add(group));
    }

    @Transactional(readOnly = true)
    public BigDecimal onDate(LoanType loanType, Long agentUserId, LocalDate date) {
        Objects.requireNonNull(loanType, "loanType must not be null");
        Objects.requireNonNull(agentUserId, "agentUserId must not be null");
        Objects.requireNonNull(date, "date must not be null");
        BigDecimal raw = ledgerRepositories.forType(loanType).journalLines()
            .cashOnDate(cashInHandAccountId(), agentUserId, date);
        return raw == null ? Money.scale(BigDecimal.ZERO) : Money.scale(raw);
    }

    @Transactional(readOnly = true)
    public List<AgentBalance> byAgent(LoanType loanType, LocalDate asOf) {
        Objects.requireNonNull(loanType, "loanType must not be null");
        Objects.requireNonNull(asOf, "asOf must not be null");
        return ledgerRepositories.forType(loanType).journalLines()
            .cashInHandByAgent(cashInHandAccountId(), asOf);
    }

    private Long cashInHandAccountId() {
        return chartOfAccounts.idOf(AccountCode.CASH_IN_HAND);
    }
}
