package com.shreenidhi.microfin.ledger;

import com.shreenidhi.microfin.ledger.domain.CashHandoverBase;
import com.shreenidhi.microfin.ledger.domain.CashHandoverRepository;
import com.shreenidhi.microfin.ledger.domain.ForeclosureBase;
import com.shreenidhi.microfin.ledger.domain.ForeclosureRepository;
import com.shreenidhi.microfin.ledger.domain.JournalEntryBase;
import com.shreenidhi.microfin.ledger.domain.JournalEntryRepository;
import com.shreenidhi.microfin.ledger.domain.JournalLineBase;
import com.shreenidhi.microfin.ledger.domain.JournalLineRepository;
import com.shreenidhi.microfin.ledger.domain.LoanAccountBase;
import com.shreenidhi.microfin.ledger.domain.LoanAccountRepository;
import com.shreenidhi.microfin.ledger.domain.LoanAllocationBase;
import com.shreenidhi.microfin.ledger.domain.LoanAllocationRepository;
import com.shreenidhi.microfin.ledger.domain.LoanChargeBase;
import com.shreenidhi.microfin.ledger.domain.LoanChargeRepository;
import com.shreenidhi.microfin.ledger.domain.LoanInstallmentBase;
import com.shreenidhi.microfin.ledger.domain.LoanInstallmentRepository;
import com.shreenidhi.microfin.ledger.domain.LoanReceiptBase;
import com.shreenidhi.microfin.ledger.domain.LoanReceiptRepository;
import com.shreenidhi.microfin.ledger.domain.LoanStatusHistoryBase;
import com.shreenidhi.microfin.ledger.domain.LoanStatusHistoryRepository;
import com.shreenidhi.microfin.ledger.domain.ReversalRequestBase;
import com.shreenidhi.microfin.ledger.domain.ReversalRequestRepository;

/** Bundle of the eleven ledger repositories for one loan schema ({@code sn_business} or {@code sn_group}). */
public record LedgerRepositorySet(
    LoanAccountRepository<? extends LoanAccountBase> accounts,
    LoanInstallmentRepository<? extends LoanInstallmentBase> installments,
    LoanChargeRepository<? extends LoanChargeBase> charges,
    LoanReceiptRepository<? extends LoanReceiptBase> receipts,
    LoanAllocationRepository<? extends LoanAllocationBase> allocations,
    CashHandoverRepository<? extends CashHandoverBase> handovers,
    LoanStatusHistoryRepository<? extends LoanStatusHistoryBase> statusHistory,
    JournalEntryRepository<? extends JournalEntryBase> journalEntries,
    JournalLineRepository<? extends JournalLineBase> journalLines,
    ReversalRequestRepository<? extends ReversalRequestBase> reversalRequests,
    ForeclosureRepository<? extends ForeclosureBase> foreclosures) {

    public LedgerRepositorySet(
        LoanAccountRepository<? extends LoanAccountBase> accounts,
        LoanInstallmentRepository<? extends LoanInstallmentBase> installments,
        LoanChargeRepository<? extends LoanChargeBase> charges,
        LoanReceiptRepository<? extends LoanReceiptBase> receipts,
        LoanAllocationRepository<? extends LoanAllocationBase> allocations,
        CashHandoverRepository<? extends CashHandoverBase> handovers,
        LoanStatusHistoryRepository<? extends LoanStatusHistoryBase> statusHistory,
        JournalEntryRepository<? extends JournalEntryBase> journalEntries,
        JournalLineRepository<? extends JournalLineBase> journalLines,
        ReversalRequestRepository<? extends ReversalRequestBase> reversalRequests
    ) {
        this(
            accounts, installments, charges, receipts, allocations,
            handovers, statusHistory, journalEntries, journalLines, reversalRequests, null);
    }
}
