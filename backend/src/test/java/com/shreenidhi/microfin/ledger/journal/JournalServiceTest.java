package com.shreenidhi.microfin.ledger.journal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.core.accounts.ChartOfAccounts;
import com.shreenidhi.microfin.core.accounts.api.AccountCode;
import com.shreenidhi.microfin.ledger.LedgerRepositories;
import com.shreenidhi.microfin.ledger.LedgerRepositorySet;
import com.shreenidhi.microfin.ledger.domain.AllocationKind;
import com.shreenidhi.microfin.ledger.domain.Direction;
import com.shreenidhi.microfin.ledger.domain.JournalEntryType;
import com.shreenidhi.microfin.ledger.domain.PaymentMode;
import com.shreenidhi.microfin.ledger.domain.business.BusinessCashHandoverRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessJournalEntry;
import com.shreenidhi.microfin.ledger.domain.business.BusinessJournalEntryRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessJournalLine;
import com.shreenidhi.microfin.ledger.domain.business.BusinessJournalLineRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccountRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAllocationRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanChargeRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanInstallmentRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanReceipt;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanReceiptRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanStatusHistoryRepository;
import com.shreenidhi.microfin.ledger.posting.AllocationPlan;
import com.shreenidhi.microfin.ledger.posting.PlannedAllocation;
import com.shreenidhi.microfin.ledger.posting.PlannedAllocation.TargetKind;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class JournalServiceTest {

    private static final Clock FIXED_CLOCK =
        Clock.fixed(Instant.parse("2026-02-20T05:00:00Z"), ZoneId.of("Asia/Kolkata"));

    private BusinessJournalEntryRepository entryRepo;
    private BusinessJournalLineRepository lineRepo;
    private ChartOfAccounts chartOfAccounts;
    private JournalService journalService;

    @BeforeEach
    void setup() {
        entryRepo = mock(BusinessJournalEntryRepository.class);
        lineRepo = mock(BusinessJournalLineRepository.class);
        chartOfAccounts = mock(ChartOfAccounts.class);

        LedgerRepositorySet businessSet = new LedgerRepositorySet(
            mock(BusinessLoanAccountRepository.class),
            mock(BusinessLoanInstallmentRepository.class),
            mock(BusinessLoanChargeRepository.class),
            mock(BusinessLoanReceiptRepository.class),
            mock(BusinessLoanAllocationRepository.class),
            mock(BusinessCashHandoverRepository.class),
            mock(BusinessLoanStatusHistoryRepository.class),
            entryRepo,
            lineRepo,
            null
        );
        LedgerRepositories ledgerRepositories = mock(LedgerRepositories.class);
        lenient().when(ledgerRepositories.forType(LoanType.BUSINESS)).thenReturn(businessSet);

        long id = 1L;
        for (AccountCode code : AccountCode.values()) {
            lenient().when(chartOfAccounts.idOf(code)).thenReturn(id++);
        }
        lenient().when(entryRepo.saveAndFlush(any())).thenAnswer(inv -> {
            BusinessJournalEntry e = inv.getArgument(0);
            e.setId(99L);
            return e;
        });

        journalService = new JournalService(ledgerRepositories, chartOfAccounts, FIXED_CLOCK);
    }

    @Test // U13
    void receiptEntryBalances() {
        AllocationPlan plan = new AllocationPlan(
            List.of(new PlannedAllocation(TargetKind.CHARGE, 1L, AllocationKind.PENALTY, new BigDecimal("50.00"))),
            new BigDecimal("50.00"),
            BigDecimal.ZERO,
            new BigDecimal("147.96"),
            new BigDecimal("802.04")
        );
        BusinessLoanReceipt cashReceipt = new BusinessLoanReceipt();
        cashReceipt.setId(10L);
        cashReceipt.setLoanId(1L);
        cashReceipt.setReceiptNumber("B001/25-26/00001");
        cashReceipt.setRequestId("req-12345678");
        cashReceipt.setReceiptDate(LocalDate.of(2026, 2, 20));
        cashReceipt.setMode(PaymentMode.CASH);

        journalService.postReceipt(LoanType.BUSINESS, cashReceipt, plan, 7L);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<BusinessJournalLine>> linesCaptor = ArgumentCaptor.forClass(List.class);
        verify(lineRepo).saveAll(linesCaptor.capture());
        List<BusinessJournalLine> cashLines = linesCaptor.getValue();
        assertThat(cashLines).hasSize(5);
        assertThat(sum(cashLines, Direction.DEBIT)).isEqualByComparingTo("1147.96");
        assertThat(sum(cashLines, Direction.CREDIT)).isEqualByComparingTo("1147.96");
        assertThat(cashLines.get(0).getAccountId()).isEqualTo(1L); // CASH_IN_HAND
        assertThat(cashLines.get(0).getAgentUserId()).isEqualTo(7L);

        // UPI -> BANK line, no agentUserId
        cashReceipt.setMode(PaymentMode.UPI);
        journalService.postReceipt(LoanType.BUSINESS, cashReceipt, plan, 7L);
        verify(lineRepo, org.mockito.Mockito.times(2)).saveAll(linesCaptor.capture());
        List<BusinessJournalLine> upiLines = linesCaptor.getValue();
        assertThat(upiLines.get(0).getAccountId()).isEqualTo(2L); // BANK
        assertThat(upiLines.get(0).getAgentUserId()).isNull();
    }

    @Test // U14
    void unbalancedRejected() {
        JournalEntryRequest unbalanced = new JournalEntryRequest(
            JournalEntryType.RECEIPT, LocalDate.of(2026, 2, 20), 1L, "loan_receipt", 1L, "Bad", null, null,
            List.of(
                new JournalLineRequest(AccountCode.CASH_IN_HAND, Direction.DEBIT, new BigDecimal("100.00"), 1L, null),
                new JournalLineRequest(AccountCode.LOAN_RECEIVABLE, Direction.CREDIT, new BigDecimal("99.00"), null, null)
            )
        );
        assertThatThrownBy(() -> journalService.post(LoanType.BUSINESS, unbalanced))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("JOURNAL_UNBALANCED");

        JournalEntryRequest emptyAfterZeroSkip = new JournalEntryRequest(
            JournalEntryType.RECEIPT, LocalDate.of(2026, 2, 20), 1L, "loan_receipt", 1L, "Empty", null, null,
            List.of(new JournalLineRequest(AccountCode.CASH_IN_HAND, Direction.DEBIT, BigDecimal.ZERO, 1L, null))
        );
        assertThatThrownBy(() -> journalService.post(LoanType.BUSINESS, emptyAfterZeroSkip))
            .isInstanceOf(IllegalStateException.class);

        // Zero-amount line is skipped cleanly when non-zero lines balance
        JournalEntryRequest withZeroLine = new JournalEntryRequest(
            JournalEntryType.RECEIPT, LocalDate.of(2026, 2, 20), 1L, "loan_receipt", 2L, "Skip zero", null, null,
            List.of(
                new JournalLineRequest(AccountCode.CASH_IN_HAND, Direction.DEBIT, new BigDecimal("100.00"), 1L, null),
                new JournalLineRequest(AccountCode.PENALTY_RECEIVABLE, Direction.CREDIT, BigDecimal.ZERO, null, null),
                new JournalLineRequest(AccountCode.LOAN_RECEIVABLE, Direction.CREDIT, new BigDecimal("100.00"), null, null)
            )
        );
        journalService.post(LoanType.BUSINESS, withZeroLine);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<BusinessJournalLine>> linesCaptor = ArgumentCaptor.forClass(List.class);
        verify(lineRepo).saveAll(linesCaptor.capture());
        assertThat(linesCaptor.getValue()).hasSize(2);
    }

    @Test // U15
    void disbursementEntry() {
        journalService.postDisbursement(
            LoanType.BUSINESS,
            50L,
            new BigDecimal("100000.00"),
            new BigDecimal("18000.00"),
            PaymentMode.BANK_TRANSFER,
            LocalDate.of(2026, 1, 15),
            "disb-50"
        );

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<BusinessJournalLine>> linesCaptor = ArgumentCaptor.forClass(List.class);
        verify(lineRepo).saveAll(linesCaptor.capture());
        List<BusinessJournalLine> lines = linesCaptor.getValue();
        assertThat(lines).hasSize(3);
        assertThat(lines.get(0).getAccountId()).isEqualTo(3L); // LOAN_RECEIVABLE
        assertThat(lines.get(0).getDirection()).isEqualTo(Direction.DEBIT);
        assertThat(lines.get(0).getAmount()).isEqualByComparingTo("118000.00");

        assertThat(lines.get(1).getAccountId()).isEqualTo(2L); // BANK
        assertThat(lines.get(1).getDirection()).isEqualTo(Direction.CREDIT);
        assertThat(lines.get(1).getAmount()).isEqualByComparingTo("100000.00");

        assertThat(lines.get(2).getAccountId()).isEqualTo(6L); // UNEARNED_INTEREST
        assertThat(lines.get(2).getDirection()).isEqualTo(Direction.CREDIT);
        assertThat(lines.get(2).getAmount()).isEqualByComparingTo("18000.00");
    }

    @Test // T-37 U3
    void handoverLinesBalancedAndAttributed() {
        List<JournalLineRequest> lines = PostingRules.handoverLines(new BigDecimal("3000.00"), 7L);
        assertThat(lines).hasSize(2);
        assertThat(lines.get(0).account()).isEqualTo(AccountCode.CASH_AT_BRANCH);
        assertThat(lines.get(0).direction()).isEqualTo(Direction.DEBIT);
        assertThat(lines.get(0).amount()).isEqualByComparingTo("3000.00");
        assertThat(lines.get(0).agentUserId()).isNull();

        assertThat(lines.get(1).account()).isEqualTo(AccountCode.CASH_IN_HAND);
        assertThat(lines.get(1).direction()).isEqualTo(Direction.CREDIT);
        assertThat(lines.get(1).amount()).isEqualByComparingTo("3000.00");
        assertThat(lines.get(1).agentUserId()).isEqualTo(7L);

        assertThat(PostingRules.handoverLines(BigDecimal.ZERO, 7L)).isEmpty();
    }

    @Test // T-37 U4
    void loanIdRequiredExceptForHandover() {
        JournalEntryRequest receiptWithoutLoan = new JournalEntryRequest(
            JournalEntryType.RECEIPT,
            LocalDate.of(2026, 2, 20),
            null,
            "loan_receipt",
            1L,
            "Missing loan",
            null,
            null,
            List.of(
                new JournalLineRequest(AccountCode.CASH_IN_HAND, Direction.DEBIT, new BigDecimal("100.00"), 7L, null),
                new JournalLineRequest(AccountCode.LOAN_RECEIVABLE, Direction.CREDIT, new BigDecimal("100.00"), null, null)
            )
        );
        assertThatThrownBy(() -> journalService.post(LoanType.BUSINESS, receiptWithoutLoan))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("loanId is required");

        JournalEntryRequest handoverWithoutLoan = new JournalEntryRequest(
            JournalEntryType.HANDOVER,
            LocalDate.of(2026, 2, 20),
            null,
            "cash_handover",
            5L,
            "Cash handover Agent 20-02-2026 branch B901",
            null,
            null,
            PostingRules.handoverLines(new BigDecimal("3000.00"), 7L)
        );
        BusinessJournalEntry saved = (BusinessJournalEntry) journalService.post(LoanType.BUSINESS, handoverWithoutLoan);
        assertThat(saved.getLoanId()).isNull();
        assertThat(saved.getEntryType()).isEqualTo(JournalEntryType.HANDOVER);
    }

    private static BigDecimal sum(List<BusinessJournalLine> lines, Direction dir) {
        return lines.stream()
            .filter(l -> l.getDirection() == dir)
            .map(BusinessJournalLine::getAmount)
            .reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
