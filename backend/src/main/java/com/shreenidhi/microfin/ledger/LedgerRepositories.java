package com.shreenidhi.microfin.ledger;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.ledger.domain.business.BusinessCashHandoverRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessForeclosureRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessJournalEntryRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessJournalLineRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccountRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAllocationRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanChargeRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanInstallmentRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanReceiptRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanStatusHistoryRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessReversalRequestRepository;
import com.shreenidhi.microfin.ledger.domain.group.GroupCashHandoverRepository;
import com.shreenidhi.microfin.ledger.domain.group.GroupForeclosureRepository;
import com.shreenidhi.microfin.ledger.domain.group.GroupJournalEntryRepository;
import com.shreenidhi.microfin.ledger.domain.group.GroupJournalLineRepository;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanAccountRepository;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanAllocationRepository;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanChargeRepository;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanInstallmentRepository;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanReceiptRepository;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanStatusHistoryRepository;
import com.shreenidhi.microfin.ledger.domain.group.GroupReversalRequestRepository;
import java.util.Objects;
import org.springframework.stereotype.Component;

/** Single lookup point resolving the schema-specific repository set for a {@link LoanType}. */
@Component
public class LedgerRepositories {

    private final LedgerRepositorySet business;
    private final LedgerRepositorySet group;

    public LedgerRepositories(
        BusinessLoanAccountRepository businessAccounts,
        BusinessLoanInstallmentRepository businessInstallments,
        BusinessLoanChargeRepository businessCharges,
        BusinessLoanReceiptRepository businessReceipts,
        BusinessLoanAllocationRepository businessAllocations,
        BusinessCashHandoverRepository businessHandovers,
        BusinessLoanStatusHistoryRepository businessStatusHistory,
        BusinessJournalEntryRepository businessJournalEntries,
        BusinessJournalLineRepository businessJournalLines,
        BusinessReversalRequestRepository businessReversalRequests,
        BusinessForeclosureRepository businessForeclosures,
        GroupLoanAccountRepository groupAccounts,
        GroupLoanInstallmentRepository groupInstallments,
        GroupLoanChargeRepository groupCharges,
        GroupLoanReceiptRepository groupReceipts,
        GroupLoanAllocationRepository groupAllocations,
        GroupCashHandoverRepository groupHandovers,
        GroupLoanStatusHistoryRepository groupStatusHistory,
        GroupJournalEntryRepository groupJournalEntries,
        GroupJournalLineRepository groupJournalLines,
        GroupReversalRequestRepository groupReversalRequests,
        GroupForeclosureRepository groupForeclosures) {
        this.business = new LedgerRepositorySet(
            businessAccounts,
            businessInstallments,
            businessCharges,
            businessReceipts,
            businessAllocations,
            businessHandovers,
            businessStatusHistory,
            businessJournalEntries,
            businessJournalLines,
            businessReversalRequests,
            businessForeclosures);
        this.group = new LedgerRepositorySet(
            groupAccounts,
            groupInstallments,
            groupCharges,
            groupReceipts,
            groupAllocations,
            groupHandovers,
            groupStatusHistory,
            groupJournalEntries,
            groupJournalLines,
            groupReversalRequests,
            groupForeclosures);
    }

    /** Returns the repository bundle bound to the schema for {@code loanType}. */
    public LedgerRepositorySet forType(LoanType loanType) {
        Objects.requireNonNull(loanType, "loanType must not be null");
        return switch (loanType) {
            case BUSINESS -> business;
            case GROUP -> group;
        };
    }
}
