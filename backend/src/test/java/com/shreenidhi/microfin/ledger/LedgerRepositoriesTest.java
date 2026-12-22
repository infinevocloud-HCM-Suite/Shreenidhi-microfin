package com.shreenidhi.microfin.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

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
import org.junit.jupiter.api.Test;

class LedgerRepositoriesTest {

    @Test
    void returnsDistinctSchemaSpecificSetsPerLoanType() {
        BusinessLoanAccountRepository bizAccounts = mock(BusinessLoanAccountRepository.class);
        BusinessLoanInstallmentRepository bizInstallments = mock(BusinessLoanInstallmentRepository.class);
        BusinessLoanChargeRepository bizCharges = mock(BusinessLoanChargeRepository.class);
        BusinessLoanReceiptRepository bizReceipts = mock(BusinessLoanReceiptRepository.class);
        BusinessLoanAllocationRepository bizAllocations = mock(BusinessLoanAllocationRepository.class);
        BusinessCashHandoverRepository bizHandovers = mock(BusinessCashHandoverRepository.class);
        BusinessLoanStatusHistoryRepository bizHistory = mock(BusinessLoanStatusHistoryRepository.class);
        BusinessJournalEntryRepository bizJournalEntries = mock(BusinessJournalEntryRepository.class);
        BusinessJournalLineRepository bizJournalLines = mock(BusinessJournalLineRepository.class);
        BusinessReversalRequestRepository bizReversalRequests = mock(BusinessReversalRequestRepository.class);
        BusinessForeclosureRepository bizForeclosures = mock(BusinessForeclosureRepository.class);

        GroupLoanAccountRepository grpAccounts = mock(GroupLoanAccountRepository.class);
        GroupLoanInstallmentRepository grpInstallments = mock(GroupLoanInstallmentRepository.class);
        GroupLoanChargeRepository grpCharges = mock(GroupLoanChargeRepository.class);
        GroupLoanReceiptRepository grpReceipts = mock(GroupLoanReceiptRepository.class);
        GroupLoanAllocationRepository grpAllocations = mock(GroupLoanAllocationRepository.class);
        GroupCashHandoverRepository grpHandovers = mock(GroupCashHandoverRepository.class);
        GroupLoanStatusHistoryRepository grpHistory = mock(GroupLoanStatusHistoryRepository.class);
        GroupJournalEntryRepository grpJournalEntries = mock(GroupJournalEntryRepository.class);
        GroupJournalLineRepository grpJournalLines = mock(GroupJournalLineRepository.class);
        GroupReversalRequestRepository grpReversalRequests = mock(GroupReversalRequestRepository.class);
        GroupForeclosureRepository grpForeclosures = mock(GroupForeclosureRepository.class);

        LedgerRepositories lookup = new LedgerRepositories(
            bizAccounts, bizInstallments, bizCharges, bizReceipts, bizAllocations, bizHandovers, bizHistory,
            bizJournalEntries, bizJournalLines, bizReversalRequests, bizForeclosures,
            grpAccounts, grpInstallments, grpCharges, grpReceipts, grpAllocations, grpHandovers, grpHistory,
            grpJournalEntries, grpJournalLines, grpReversalRequests, grpForeclosures);

        LedgerRepositorySet businessSet = lookup.forType(LoanType.BUSINESS);
        LedgerRepositorySet groupSet = lookup.forType(LoanType.GROUP);

        assertThat(businessSet).isNotSameAs(groupSet);
        assertThat(businessSet.accounts()).isSameAs(bizAccounts);
        assertThat(businessSet.installments()).isSameAs(bizInstallments);
        assertThat(businessSet.charges()).isSameAs(bizCharges);
        assertThat(businessSet.receipts()).isSameAs(bizReceipts);
        assertThat(businessSet.allocations()).isSameAs(bizAllocations);
        assertThat(businessSet.handovers()).isSameAs(bizHandovers);
        assertThat(businessSet.statusHistory()).isSameAs(bizHistory);
        assertThat(businessSet.journalEntries()).isSameAs(bizJournalEntries);
        assertThat(businessSet.journalLines()).isSameAs(bizJournalLines);
        assertThat(businessSet.foreclosures()).isSameAs(bizForeclosures);

        assertThat(groupSet.accounts()).isSameAs(grpAccounts);
        assertThat(groupSet.installments()).isSameAs(grpInstallments);
        assertThat(groupSet.charges()).isSameAs(grpCharges);
        assertThat(groupSet.receipts()).isSameAs(grpReceipts);
        assertThat(groupSet.allocations()).isSameAs(grpAllocations);
        assertThat(groupSet.handovers()).isSameAs(grpHandovers);
        assertThat(groupSet.statusHistory()).isSameAs(grpHistory);
        assertThat(groupSet.journalEntries()).isSameAs(grpJournalEntries);
        assertThat(groupSet.journalLines()).isSameAs(grpJournalLines);
        assertThat(groupSet.foreclosures()).isSameAs(grpForeclosures);
    }
}
