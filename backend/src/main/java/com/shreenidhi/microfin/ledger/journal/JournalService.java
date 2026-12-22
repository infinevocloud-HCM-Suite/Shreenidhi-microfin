package com.shreenidhi.microfin.ledger.journal;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.money.Money;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.accounts.ChartOfAccounts;
import com.shreenidhi.microfin.core.accounts.api.AccountCode;
import com.shreenidhi.microfin.core.accounts.api.AccountType;
import com.shreenidhi.microfin.core.accounts.api.AccountView;
import com.shreenidhi.microfin.ledger.LedgerRepositories;
import com.shreenidhi.microfin.ledger.LedgerRepositorySet;
import com.shreenidhi.microfin.ledger.domain.CashHandoverBase;
import com.shreenidhi.microfin.ledger.domain.Direction;
import com.shreenidhi.microfin.ledger.domain.JournalEntryBase;
import com.shreenidhi.microfin.ledger.domain.JournalEntryRepository;
import com.shreenidhi.microfin.ledger.domain.JournalEntryRepository.AccountDirectionTotal;
import com.shreenidhi.microfin.ledger.domain.JournalEntryType;
import com.shreenidhi.microfin.ledger.domain.JournalLineBase;
import com.shreenidhi.microfin.ledger.domain.JournalLineRepository;
import com.shreenidhi.microfin.ledger.domain.LoanChargeBase;
import com.shreenidhi.microfin.ledger.domain.LoanReceiptBase;
import com.shreenidhi.microfin.ledger.domain.PaymentMode;
import com.shreenidhi.microfin.ledger.domain.business.BusinessJournalEntry;
import com.shreenidhi.microfin.ledger.domain.business.BusinessJournalLine;
import com.shreenidhi.microfin.ledger.domain.group.GroupJournalEntry;
import com.shreenidhi.microfin.ledger.domain.group.GroupJournalLine;
import com.shreenidhi.microfin.ledger.journal.api.TrialBalance;
import com.shreenidhi.microfin.ledger.journal.api.TrialBalanceRow;
import com.shreenidhi.microfin.ledger.posting.AllocationPlan;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Double-entry general ledger service across {@code sn_business} and {@code sn_group}. */
@Slf4j
@Service
@RequiredArgsConstructor
public class JournalService {

    private final LedgerRepositories ledgerRepositories;
    private final ChartOfAccounts chartOfAccounts;
    private final Clock clock;

    /** Posts a balanced journal entry inside the caller's active transaction. */
    @Transactional(propagation = Propagation.MANDATORY)
    public JournalEntryBase post(LoanType loanType, JournalEntryRequest request) {
        Objects.requireNonNull(loanType, "loanType must not be null");
        Objects.requireNonNull(request, "request must not be null");
        if (request.loanId() == null && request.entryType() != JournalEntryType.HANDOVER) {
            throw new IllegalStateException("loanId is required for journal entry type " + request.entryType());
        }

        List<JournalLineRequest> nonZeroLines = new ArrayList<>();
        BigDecimal debitTotal = BigDecimal.ZERO;
        BigDecimal creditTotal = BigDecimal.ZERO;

        if (request.lines() != null) {
            for (JournalLineRequest line : request.lines()) {
                if (line.amount() == null || line.amount().compareTo(BigDecimal.ZERO) == 0) {
                    continue;
                }
                if (line.amount().compareTo(BigDecimal.ZERO) < 0) {
                    throw new IllegalStateException("JOURNAL_UNBALANCED: negative line amount on " + line.account());
                }
                BigDecimal amt = Money.scale(line.amount());
                if (line.direction() == Direction.DEBIT) {
                    debitTotal = debitTotal.add(amt);
                } else {
                    creditTotal = creditTotal.add(amt);
                }
                nonZeroLines.add(new JournalLineRequest(
                    line.account(), line.direction(), amt, line.agentUserId(), line.memo()));
            }
        }

        if (nonZeroLines.isEmpty()) {
            log.error("Refusing empty journal entry type={} source={}:{}",
                request.entryType(), request.sourceTable(), request.sourceId());
            throw new IllegalStateException("JOURNAL_UNBALANCED: journal entry has no non-zero lines");
        }
        if (Money.scale(debitTotal).compareTo(Money.scale(creditTotal)) != 0) {
            log.error("Refusing unbalanced journal entry type={} source={}:{} debits={} credits={} lines={}",
                request.entryType(), request.sourceTable(), request.sourceId(), debitTotal, creditTotal, nonZeroLines);
            throw new IllegalStateException("JOURNAL_UNBALANCED");
        }

        LedgerRepositorySet repos = ledgerRepositories.forType(loanType);
        JournalEntryBase entry = newEntry(loanType);
        entry.setEntryDate(request.entryDate());
        entry.setEntryType(request.entryType());
        entry.setLoanId(request.loanId());
        entry.setSourceTable(request.sourceTable());
        entry.setSourceId(request.sourceId());
        entry.setDescription(request.description());
        entry.setRequestId(request.requestId());
        entry.setReversalOfEntryId(request.reversalOfEntryId());
        entry.setPostedAt(AppTime.now(clock));

        JournalEntryBase savedEntry = saveEntry(repos, entry);

        List<JournalLineBase> lines = new ArrayList<>(nonZeroLines.size());
        int lineNo = 1;
        for (JournalLineRequest reqLine : nonZeroLines) {
            JournalLineBase line = newLine(loanType);
            line.setEntryId(savedEntry.getId());
            line.setLineNo(lineNo++);
            line.setAccountId(chartOfAccounts.idOf(reqLine.account()));
            line.setDirection(reqLine.direction());
            line.setAmount(reqLine.amount());
            line.setAgentUserId(reqLine.agentUserId());
            line.setMemo(reqLine.memo());
            lines.add(line);
        }
        saveLines(repos, lines);
        return savedEntry;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public JournalEntryBase postReceipt(
        LoanType loanType,
        LoanReceiptBase receipt,
        AllocationPlan plan,
        Long collectedBy
    ) {
        return post(loanType, new JournalEntryRequest(
            JournalEntryType.RECEIPT,
            receipt.getReceiptDate(),
            receipt.getLoanId(),
            "loan_receipt",
            receipt.getId(),
            "Receipt " + receipt.getReceiptNumber(),
            receipt.getRequestId(),
            null,
            PostingRules.receiptLines(plan, receipt.getMode(), collectedBy)
        ));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public JournalEntryBase postDisbursement(
        LoanType loanType,
        Long loanId,
        BigDecimal principal,
        BigDecimal totalInterest,
        PaymentMode mode,
        LocalDate disbursedOn,
        String requestId
    ) {
        return post(loanType, new JournalEntryRequest(
            JournalEntryType.DISBURSEMENT,
            disbursedOn,
            loanId,
            "loan_account",
            loanId,
            "Loan disbursement",
            requestId,
            null,
            PostingRules.disbursementLines(principal, totalInterest, mode)
        ));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public JournalEntryBase postHandover(
        LoanType loanType,
        CashHandoverBase handover,
        String description
    ) {
        Objects.requireNonNull(handover, "handover must not be null");
        String safeDesc = description == null ? null : (description.length() > 200 ? description.substring(0, 200) : description);
        return post(loanType, new JournalEntryRequest(
            JournalEntryType.HANDOVER,
            handover.getHandoverDate(),
            null,
            "cash_handover",
            handover.getId(),
            safeDesc,
            null,
            null,
            PostingRules.handoverLines(handover.getCashHanded(), handover.getAgentUserId())
        ));
    }

    /** Posts a {@code REVERSAL} entry mirroring the original receipt's entry (T-38 rule 16). */
    @Transactional(propagation = Propagation.MANDATORY)
    public JournalEntryBase postReversal(
        LoanType loanType,
        Long originalEntryId,
        LoanReceiptBase reversalReceipt
    ) {
        LedgerRepositorySet repos = ledgerRepositories.forType(loanType);
        List<? extends JournalLineBase> originalLines =
            repos.journalLines().findByEntryIdOrderByLineNoAsc(originalEntryId);
        if (originalLines.isEmpty()) {
            throw new IllegalStateException("Original journal entry has no lines: " + originalEntryId);
        }
        return post(loanType, new JournalEntryRequest(
            JournalEntryType.REVERSAL,
            reversalReceipt.getReceiptDate(),
            reversalReceipt.getLoanId(),
            "loan_receipt",
            reversalReceipt.getId(),
            "Reversal of receipt " + reversalReceipt.getReceiptNumber(),
            reversalReceipt.getRequestId(),
            originalEntryId,
            PostingRules.reversalLines(originalLines, chartOfAccounts::codeOf)
        ));
    }

    /** Posts a {@code CHARGE} entry for a cheque bounce penalty (T-38 rule 18). */
    @Transactional(propagation = Propagation.MANDATORY)
    public JournalEntryBase postBounceCharge(LoanType loanType, LoanChargeBase bounceCharge) {
        return post(loanType, new JournalEntryRequest(
            JournalEntryType.CHARGE,
            bounceCharge.getChargedOn(),
            bounceCharge.getLoanId(),
            "loan_charge",
            bounceCharge.getId(),
            "Bounce charge " + bounceCharge.getPeriodKey(),
            "CHG-" + bounceCharge.getId(),
            null,
            PostingRules.bounceChargeLines(bounceCharge.getAmount())
        ));
    }

    /** Posts a {@code REBATE} entry clearing unearned interest against loan receivable (T-12 rule 22). */
    @Transactional(propagation = Propagation.MANDATORY)
    public JournalEntryBase postRebate(LoanType loanType, LoanChargeBase rebateCharge) {
        BigDecimal rebate = rebateCharge.getAmount().negate();
        return post(loanType, new JournalEntryRequest(
            JournalEntryType.REBATE,
            rebateCharge.getChargedOn(),
            rebateCharge.getLoanId(),
            "loan_charge",
            rebateCharge.getId(),
            "Foreclosure rebate " + rebateCharge.getPeriodKey(),
            "FCL-REB-" + rebateCharge.getId(),
            null,
            PostingRules.rebateLines(rebate)
        ));
    }

    /** Asserts the loan's journal nets for receivable and unearned interest accounts are zero (T-12 §8 step 6). */
    @Transactional(propagation = Propagation.MANDATORY)
    public void assertForeclosureNetsZero(LoanType loanType, Long loanId) {
        Map<Long, BigDecimal> debits = new HashMap<>();
        Map<Long, BigDecimal> credits = new HashMap<>();
        accumulate(ledgerRepositories.forType(loanType).journalEntries().loanTotals(loanId), debits, credits);
        BigDecimal zero = Money.scale(BigDecimal.ZERO);
        for (AccountCode code : List.of(
            AccountCode.LOAN_RECEIVABLE,
            AccountCode.PENALTY_RECEIVABLE,
            AccountCode.FEE_RECEIVABLE,
            AccountCode.UNEARNED_INTEREST
        )) {
            Long accountId = chartOfAccounts.idOf(code);
            BigDecimal net = Money.scale(debits.getOrDefault(accountId, zero)
                .subtract(credits.getOrDefault(accountId, zero)));
            if (net.compareTo(zero) != 0) {
                throw new IllegalStateException(
                    "Loan " + loanId + " account " + code + " did not net to zero after foreclosure: " + net);
            }
        }
    }

    @Transactional(readOnly = true)
    public TrialBalance trialBalance(LoanType loanType, LocalDate asOf) {
        Objects.requireNonNull(asOf, "asOf must not be null");
        Map<Long, BigDecimal> debits = new HashMap<>();
        Map<Long, BigDecimal> credits = new HashMap<>();

        if (loanType == null) {
            accumulate(ledgerRepositories.forType(LoanType.BUSINESS).journalEntries().trialBalance(asOf),
                debits, credits);
            accumulate(ledgerRepositories.forType(LoanType.GROUP).journalEntries().trialBalance(asOf),
                debits, credits);
        } else {
            accumulate(ledgerRepositories.forType(loanType).journalEntries().trialBalance(asOf),
                debits, credits);
        }

        BigDecimal zero = Money.scale(BigDecimal.ZERO);
        BigDecimal totalDebit = zero;
        BigDecimal totalCredit = zero;
        List<TrialBalanceRow> rows = new ArrayList<>();

        for (AccountView account : chartOfAccounts.all()) {
            BigDecimal debit = Money.scale(debits.getOrDefault(account.id(), zero));
            BigDecimal credit = Money.scale(credits.getOrDefault(account.id(), zero));
            BigDecimal balance = (account.type() == AccountType.ASSET || account.type() == AccountType.EXPENSE)
                ? Money.scale(debit.subtract(credit))
                : Money.scale(credit.subtract(debit));
            rows.add(new TrialBalanceRow(account.code(), account.name(), account.type(), debit, credit, balance));
            totalDebit = totalDebit.add(debit);
            totalCredit = totalCredit.add(credit);
        }

        return new TrialBalance(asOf, loanType, List.copyOf(rows), Money.scale(totalDebit), Money.scale(totalCredit));
    }

    private static void accumulate(
        List<AccountDirectionTotal> rows,
        Map<Long, BigDecimal> debits,
        Map<Long, BigDecimal> credits
    ) {
        for (AccountDirectionTotal row : rows) {
            BigDecimal amount = row.getTotal() == null ? BigDecimal.ZERO : Money.scale(row.getTotal());
            if (row.getDirection() == Direction.DEBIT) {
                debits.merge(row.getAccountId(), amount, BigDecimal::add);
            } else {
                credits.merge(row.getAccountId(), amount, BigDecimal::add);
            }
        }
    }

    private static JournalEntryBase newEntry(LoanType loanType) {
        return switch (loanType) {
            case BUSINESS -> new BusinessJournalEntry();
            case GROUP -> new GroupJournalEntry();
        };
    }

    private static JournalLineBase newLine(LoanType loanType) {
        return switch (loanType) {
            case BUSINESS -> new BusinessJournalLine();
            case GROUP -> new GroupJournalLine();
        };
    }

    @SuppressWarnings("unchecked")
    private static JournalEntryBase saveEntry(LedgerRepositorySet repos, JournalEntryBase entry) {
        JournalEntryRepository<JournalEntryBase> repo =
            (JournalEntryRepository<JournalEntryBase>) repos.journalEntries();
        return repo.saveAndFlush(entry);
    }

    @SuppressWarnings("unchecked")
    private static void saveLines(LedgerRepositorySet repos, List<JournalLineBase> lines) {
        JournalLineRepository<JournalLineBase> repo =
            (JournalLineRepository<JournalLineBase>) repos.journalLines();
        repo.saveAll(lines);
    }
}
