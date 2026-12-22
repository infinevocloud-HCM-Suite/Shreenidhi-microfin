package com.shreenidhi.microfin.ledger.posting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ConflictException;
import com.shreenidhi.microfin.common.security.JobActor;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.core.audit.AuditEvent;
import com.shreenidhi.microfin.core.audit.AuditLogService;
import com.shreenidhi.microfin.core.numbers.NumberGenerator;
import com.shreenidhi.microfin.core.numbers.domain.NumberKind;
import com.shreenidhi.microfin.core.settings.AppSettings;
import com.shreenidhi.microfin.ledger.LedgerRepositories;
import com.shreenidhi.microfin.ledger.LedgerRepositorySet;
import com.shreenidhi.microfin.ledger.domain.AllocationKind;
import com.shreenidhi.microfin.ledger.domain.ChargeType;
import com.shreenidhi.microfin.ledger.domain.InstallmentStatus;
import com.shreenidhi.microfin.ledger.domain.JournalEntryType;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.domain.PaymentMode;
import com.shreenidhi.microfin.ledger.domain.ReceiptStatus;
import com.shreenidhi.microfin.ledger.domain.ReversalKind;
import com.shreenidhi.microfin.ledger.domain.ReversalStatus;
import com.shreenidhi.microfin.ledger.domain.business.BusinessJournalEntry;
import com.shreenidhi.microfin.ledger.domain.business.BusinessJournalEntryRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessJournalLineRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccount;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccountRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAllocation;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAllocationRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanCharge;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanChargeRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanInstallment;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanInstallmentRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanReceipt;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanReceiptRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessReversalRequest;
import com.shreenidhi.microfin.ledger.domain.business.BusinessReversalRequestRepository;
import com.shreenidhi.microfin.ledger.journal.JournalService;
import com.shreenidhi.microfin.ledger.reversal.ReversalAuditListener;
import com.shreenidhi.microfin.ledger.reversal.ReversalSettings;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;

class ReversalPostingServiceTest {

    private BusinessLoanAccountRepository accountRepo;
    private BusinessLoanInstallmentRepository instRepo;
    private BusinessLoanChargeRepository chargeRepo;
    private BusinessLoanReceiptRepository receiptRepo;
    private BusinessLoanAllocationRepository allocRepo;
    private BusinessJournalEntryRepository entryRepo;
    private NumberGenerator numberGenerator;
    private JournalService journalService;
    private AppSettings appSettings;
    private ApplicationEventPublisher eventPublisher;
    private ReversalPostingService service;

    private final LocalDate today = LocalDate.of(2026, 2, 22);
    private final List<BusinessLoanCharge> storedCharges = new ArrayList<>();
    private final List<BusinessLoanAllocation> storedAllocations = new ArrayList<>();

    @BeforeEach
    void setUp() {
        accountRepo = mock(BusinessLoanAccountRepository.class);
        instRepo = mock(BusinessLoanInstallmentRepository.class);
        chargeRepo = mock(BusinessLoanChargeRepository.class);
        receiptRepo = mock(BusinessLoanReceiptRepository.class);
        allocRepo = mock(BusinessLoanAllocationRepository.class);
        entryRepo = mock(BusinessJournalEntryRepository.class);
        numberGenerator = mock(NumberGenerator.class);
        journalService = mock(JournalService.class);
        appSettings = mock(AppSettings.class);
        eventPublisher = mock(ApplicationEventPublisher.class);

        BusinessReversalRequestRepository requestRepo = mock(BusinessReversalRequestRepository.class);
        when(requestRepo.saveAndFlush(any())).thenAnswer(inv -> {
            BusinessReversalRequest req = inv.getArgument(0);
            if (req.getId() == null) {
                req.setId(500L);
            }
            return req;
        });

        LedgerRepositorySet set = new LedgerRepositorySet(
            accountRepo, instRepo, chargeRepo, receiptRepo, allocRepo,
            null, null, entryRepo, mock(BusinessJournalLineRepository.class), requestRepo);
        LedgerRepositories repos = mock(LedgerRepositories.class);
        when(repos.forType(LoanType.BUSINESS)).thenReturn(set);

        Clock clock = Clock.fixed(Instant.parse("2026-02-22T05:00:00Z"), ZoneId.of("Asia/Kolkata"));
        service = new ReversalPostingService(
            repos, numberGenerator, journalService, appSettings, eventPublisher, clock);

        storedCharges.clear();
        storedAllocations.clear();
        when(chargeRepo.findByLoanIdAndAmountGreaterThanOrderByChargedOnAscIdAsc(anyLong(), any()))
            .thenAnswer(inv -> List.copyOf(storedCharges));
        when(chargeRepo.findReversedChargeIds(anyLong())).thenReturn(List.of());
        when(allocRepo.findByChargeIdIn(any())).thenAnswer(inv -> List.copyOf(storedAllocations));
        when(receiptRepo.saveAndFlush(any())).thenAnswer(inv -> {
            BusinessLoanReceipt r = inv.getArgument(0);
            if (r.getId() == null) {
                r.setId(200L);
            }
            return r;
        });
        when(allocRepo.saveAllAndFlush(any())).thenAnswer(inv -> {
            List<BusinessLoanAllocation> list = inv.getArgument(0);
            storedAllocations.addAll(list);
            return list;
        });
        when(chargeRepo.saveAndFlush(any())).thenAnswer(inv -> {
            BusinessLoanCharge c = inv.getArgument(0);
            if (c.getId() == null) {
                c.setId(900L);
            }
            storedCharges.add(c);
            return c;
        });
        BusinessJournalEntry revEntry = new BusinessJournalEntry();
        revEntry.setId(500L);
        when(journalService.postReversal(any(), anyLong(), any())).thenReturn(revEntry);
        BusinessJournalEntry chgEntry = new BusinessJournalEntry();
        chgEntry.setId(501L);
        when(journalService.postBounceCharge(any(), any())).thenReturn(chgEntry);
    }

    @Test // U3
    void workedExample() {
        BusinessLoanAccount loan = new BusinessLoanAccount();
        loan.setId(1L);
        loan.setBranchId(1L);
        loan.setStatus(LoanStatus.ACTIVE);

        BusinessLoanReceipt original = new BusinessLoanReceipt();
        original.setId(10L);
        original.setLoanId(1L);
        original.setReceiptNumber("B001/25-26/00001");
        original.setReceiptDate(LocalDate.of(2026, 2, 20));
        original.setAmount(new BigDecimal("1000.00"));
        original.setMode(PaymentMode.CASH);
        original.setCollectedBy(5L);

        BusinessReversalRequest req = new BusinessReversalRequest();
        req.setId(7L);
        req.setLoanId(1L);
        req.setReceiptId(10L);
        req.setKind(ReversalKind.CORRECTION);
        req.setReason("Posted to the wrong loan");
        req.setRequestedBy(11L);
        req.setStatus(ReversalStatus.PENDING);

        BusinessLoanCharge penalty = new BusinessLoanCharge();
        penalty.setId(50L);
        penalty.setLoanId(1L);
        penalty.setChargeType(ChargeType.PENALTY);
        penalty.setChargedOn(LocalDate.of(2026, 2, 16));
        penalty.setAmount(new BigDecimal("50.00"));
        storedCharges.add(penalty);

        BusinessLoanInstallment i31 = inst(31L, 31, LocalDate.of(2026, 2, 15), "273.97", "49.32", "323.29",
            InstallmentStatus.PAID, LocalDate.of(2026, 2, 20));
        BusinessLoanInstallment i32 = inst(32L, 32, LocalDate.of(2026, 2, 16), "273.97", "49.32", "323.29",
            InstallmentStatus.PAID, LocalDate.of(2026, 2, 20));
        BusinessLoanInstallment i33 = inst(33L, 33, LocalDate.of(2026, 2, 17), "273.97", "49.32", "323.29",
            InstallmentStatus.PAID, LocalDate.of(2026, 2, 20));
        BusinessLoanInstallment i34 = inst(34L, 34, LocalDate.of(2026, 2, 18), "273.97", "49.32", "80.13",
            InstallmentStatus.PARTLY_PAID, null);
        List<BusinessLoanInstallment> insts = List.of(i31, i32, i33, i34);

        List<BusinessLoanAllocation> origAllocs = List.of(
            chargeAlloc(10L, 50L, "50.00"),
            instAlloc(10L, 31L, AllocationKind.PRINCIPAL, "223.29"),
            instAlloc(10L, 32L, AllocationKind.INTEREST, "49.32"),
            instAlloc(10L, 32L, AllocationKind.PRINCIPAL, "273.97"),
            instAlloc(10L, 33L, AllocationKind.INTEREST, "49.32"),
            instAlloc(10L, 33L, AllocationKind.PRINCIPAL, "273.97"),
            instAlloc(10L, 34L, AllocationKind.INTEREST, "49.32"),
            instAlloc(10L, 34L, AllocationKind.PRINCIPAL, "30.81")
        );
        storedAllocations.addAll(origAllocs);

        BusinessJournalEntry origEntry = new BusinessJournalEntry();
        origEntry.setId(300L);
        when(entryRepo.findBySourceTableAndSourceIdAndEntryType("loan_receipt", 10L, JournalEntryType.RECEIPT))
            .thenReturn(Optional.of(origEntry));
        when(numberGenerator.next(NumberKind.RECEIPT, LoanType.BUSINESS, 1L, today))
            .thenReturn("B001/25-26/00002");
        when(allocRepo.findByReceiptId(10L)).thenReturn(origAllocs);
        when(instRepo.findAllById(any())).thenReturn(insts);
        when(instRepo.findByLoanIdAndStatusNotOrderBySeqNo(1L, InstallmentStatus.PAID))
            .thenReturn(List.of(i34))
            .thenReturn(insts);

        ReversalResult res = service.post(LoanType.BUSINESS, loan, original, req, 12L);

        assertThat(res.reversalReceiptNumber()).isEqualTo("B001/25-26/00002");
        assertThat(i31.getPaidAmount()).isEqualByComparingTo("100.00");
        assertThat(i31.getStatus()).isEqualTo(InstallmentStatus.OVERDUE);
        assertThat(i31.getPaidOn()).isNull();
        assertThat(i32.getPaidAmount()).isEqualByComparingTo("0.00");
        assertThat(i32.getStatus()).isEqualTo(InstallmentStatus.OVERDUE);
        assertThat(i32.getPaidOn()).isNull();
        assertThat(i33.getPaidAmount()).isEqualByComparingTo("0.00");
        assertThat(i33.getStatus()).isEqualTo(InstallmentStatus.OVERDUE);
        assertThat(i33.getPaidOn()).isNull();
        assertThat(i34.getPaidAmount()).isEqualByComparingTo("0.00");
        assertThat(i34.getStatus()).isEqualTo(InstallmentStatus.OVERDUE);
        assertThat(i34.getPaidOn()).isNull();

        ArgumentCaptor<List<BusinessLoanAllocation>> allocCap = ArgumentCaptor.forClass(List.class);
        verify(allocRepo).saveAllAndFlush(allocCap.capture());
        List<BusinessLoanAllocation> mirrors = allocCap.getValue();
        assertThat(mirrors).hasSize(8);
        assertThat(mirrors).extracting(
            BusinessLoanAllocation::getKind,
            BusinessLoanAllocation::getInstallmentId,
            BusinessLoanAllocation::getChargeId,
            a -> a.getAmount().toPlainString()
        ).containsExactly(
            org.assertj.core.groups.Tuple.tuple(AllocationKind.PENALTY, null, 50L, "-50.00"),
            org.assertj.core.groups.Tuple.tuple(AllocationKind.PRINCIPAL, 31L, null, "-223.29"),
            org.assertj.core.groups.Tuple.tuple(AllocationKind.INTEREST, 32L, null, "-49.32"),
            org.assertj.core.groups.Tuple.tuple(AllocationKind.PRINCIPAL, 32L, null, "-273.97"),
            org.assertj.core.groups.Tuple.tuple(AllocationKind.INTEREST, 33L, null, "-49.32"),
            org.assertj.core.groups.Tuple.tuple(AllocationKind.PRINCIPAL, 33L, null, "-273.97"),
            org.assertj.core.groups.Tuple.tuple(AllocationKind.INTEREST, 34L, null, "-49.32"),
            org.assertj.core.groups.Tuple.tuple(AllocationKind.PRINCIPAL, 34L, null, "-30.81")
        );

        ArgumentCaptor<BusinessLoanReceipt> rcptCap = ArgumentCaptor.forClass(BusinessLoanReceipt.class);
        verify(receiptRepo).saveAndFlush(rcptCap.capture());
        BusinessLoanReceipt rev = rcptCap.getValue();
        assertThat(rev.getAmount()).isEqualByComparingTo("-1000.00");
        assertThat(rev.getStatus()).isEqualTo(ReceiptStatus.POSTED);
        assertThat(rev.getReversesReceiptId()).isEqualTo(10L);
        assertThat(rev.getReference()).isNull();
        assertThat(rev.getCollectedBy()).isEqualTo(5L);
        assertThat(rev.getRecordedBy()).isEqualTo(12L);
        assertThat(rev.getOutstandingAfter()).isEqualByComparingTo("1243.16");
        assertThat(rev.getInstalmentDueAfter()).isEqualByComparingTo("1193.16");
        assertThat(rev.getChargesDueAfter()).isEqualByComparingTo("50.00");

        verify(journalService).postReversal(eq(LoanType.BUSINESS), eq(300L), any());

        ArgumentCaptor<ReceiptReversed> evCap = ArgumentCaptor.forClass(ReceiptReversed.class);
        verify(eventPublisher).publishEvent(evCap.capture());
        ReceiptReversed ev = evCap.getValue();
        assertThat(ev.kind()).isEqualTo(ReversalKind.CORRECTION);
        assertThat(ev.requestId()).isEqualTo(7L);
        assertThat(ev.reason()).isEqualTo("Posted to the wrong loan");
        assertThat(ev.originalReceiptId()).isEqualTo(10L);
        assertThat(ev.reversalReceiptNumber()).isEqualTo("B001/25-26/00002");
        assertThat(ev.amount()).isEqualByComparingTo("-1000.00");
        assertThat(ev.requestedBy()).isEqualTo(11L);
        assertThat(ev.approvedBy()).isEqualTo(12L);
    }

    @Test // U4
    void instalmentStatus() {
        BusinessLoanAccount loan = new BusinessLoanAccount();
        loan.setId(1L);
        loan.setBranchId(1L);
        loan.setStatus(LoanStatus.ACTIVE);

        BusinessLoanReceipt original = new BusinessLoanReceipt();
        original.setId(10L);
        original.setLoanId(1L);
        original.setReceiptNumber("B001/25-26/00002");
        original.setReceiptDate(today);
        original.setAmount(new BigDecimal("150.00"));
        original.setMode(PaymentMode.CASH);
        original.setCollectedBy(5L);

        BusinessReversalRequest req = new BusinessReversalRequest();
        req.setId(8L);
        req.setKind(ReversalKind.CORRECTION);
        req.setReason("Undo partial");
        req.setRequestedBy(11L);

        BusinessLoanInstallment futurePartly = inst(1L, 1, today.plusDays(10), "100.00", "20.00", "120.00",
            InstallmentStatus.PAID, today);
        BusinessLoanInstallment futureZero = inst(2L, 2, today.plusDays(20), "100.00", "20.00", "50.00",
            InstallmentStatus.PARTLY_PAID, null);
        BusinessLoanInstallment earlierPaid = inst(3L, 0, today.minusDays(5), "100.00", "20.00", "120.00",
            InstallmentStatus.PAID, today.minusDays(5));

        List<BusinessLoanAllocation> origAllocs = List.of(
            instAlloc(10L, 1L, AllocationKind.PRINCIPAL, "100.00"),
            instAlloc(10L, 2L, AllocationKind.PRINCIPAL, "50.00")
        );
        BusinessJournalEntry origEntry = new BusinessJournalEntry();
        origEntry.setId(301L);
        when(entryRepo.findBySourceTableAndSourceIdAndEntryType("loan_receipt", 10L, JournalEntryType.RECEIPT))
            .thenReturn(Optional.of(origEntry));
        when(numberGenerator.next(NumberKind.RECEIPT, LoanType.BUSINESS, 1L, today))
            .thenReturn("B001/25-26/00003");
        when(allocRepo.findByReceiptId(10L)).thenReturn(origAllocs);
        when(instRepo.findAllById(any())).thenReturn(List.of(futurePartly, futureZero));
        when(instRepo.findByLoanIdAndStatusNotOrderBySeqNo(1L, InstallmentStatus.PAID))
            .thenReturn(List.of(futureZero))
            .thenReturn(List.of(futurePartly, futureZero));

        service.post(LoanType.BUSINESS, loan, original, req, 12L);

        assertThat(futurePartly.getPaidAmount()).isEqualByComparingTo("20.00");
        assertThat(futurePartly.getStatus()).isEqualTo(InstallmentStatus.PARTLY_PAID);
        assertThat(futurePartly.getPaidOn()).isNull();

        assertThat(futureZero.getPaidAmount()).isEqualByComparingTo("0.00");
        assertThat(futureZero.getStatus()).isEqualTo(InstallmentStatus.PENDING);

        assertThat(earlierPaid.getStatus()).isEqualTo(InstallmentStatus.PAID);
        assertThat(earlierPaid.getPaidAmount()).isEqualByComparingTo("120.00");
    }

    @Test // U5
    void bounceCharge() {
        BusinessLoanAccount loan = new BusinessLoanAccount();
        loan.setId(1L);
        loan.setBranchId(1L);
        loan.setStatus(LoanStatus.ACTIVE);

        BusinessLoanReceipt original = new BusinessLoanReceipt();
        original.setId(10L);
        original.setLoanId(1L);
        original.setReceiptNumber("B001/25-26/00001");
        original.setReceiptDate(today);
        original.setAmount(new BigDecimal("100.00"));
        original.setMode(PaymentMode.CHEQUE);
        original.setReference("123456");
        original.setCollectedBy(5L);

        BusinessReversalRequest req = new BusinessReversalRequest();
        req.setId(9L);
        req.setKind(ReversalKind.CHEQUE_BOUNCE);
        req.setReason("Insufficient funds");
        req.setRequestedBy(11L);

        BusinessLoanInstallment i1 = inst(1L, 1, today.plusDays(5), "100.00", "20.00", "100.00",
            InstallmentStatus.PARTLY_PAID, null);
        List<BusinessLoanAllocation> origAllocs = List.of(
            instAlloc(10L, 1L, AllocationKind.PRINCIPAL, "100.00"));

        BusinessJournalEntry origEntry = new BusinessJournalEntry();
        origEntry.setId(302L);
        when(entryRepo.findBySourceTableAndSourceIdAndEntryType("loan_receipt", 10L, JournalEntryType.RECEIPT))
            .thenReturn(Optional.of(origEntry));
        when(numberGenerator.next(NumberKind.RECEIPT, LoanType.BUSINESS, 1L, today))
            .thenReturn("B001/25-26/00002");
        when(allocRepo.findByReceiptId(10L)).thenReturn(origAllocs);
        when(instRepo.findAllById(any())).thenReturn(List.of(i1));
        when(instRepo.findByLoanIdAndStatusNotOrderBySeqNo(1L, InstallmentStatus.PAID))
            .thenReturn(List.of(i1));

        when(appSettings.getDecimal(ReversalSettings.BOUNCE_CHARGE)).thenReturn(new BigDecimal("250.00"));
        ReversalResult withCharge = service.post(LoanType.BUSINESS, loan, original, req, 12L);
        assertThat(withCharge.bounceChargeId()).isEqualTo(900L);
        assertThat(storedCharges).hasSize(1);
        assertThat(storedCharges.get(0).getChargeType()).isEqualTo(ChargeType.BOUNCE);
        assertThat(storedCharges.get(0).getPeriodKey()).isEqualTo("RCPT-10");
        verify(journalService).postBounceCharge(eq(LoanType.BUSINESS), any());

        storedCharges.clear();
        i1.setPaidAmount(new BigDecimal("100.00"));
        when(appSettings.getDecimal(ReversalSettings.BOUNCE_CHARGE)).thenReturn(BigDecimal.ZERO);
        ReversalResult noCharge = service.post(LoanType.BUSINESS, loan, original, req, 12L);
        assertThat(noCharge.bounceChargeId()).isNull();
        assertThat(storedCharges).isEmpty();
    }

    @Test
    void replaySetsJobActorMigratedFromAndSkipsSelfApprovedTag() {
        BusinessLoanAccount loan = new BusinessLoanAccount();
        loan.setId(1L);
        loan.setBranchId(1L);
        loan.setStatus(LoanStatus.ACTIVE);
        when(accountRepo.lockById(1L)).thenReturn(Optional.of(loan));

        BusinessLoanReceipt original = new BusinessLoanReceipt();
        original.setId(10L);
        original.setLoanId(1L);
        original.setReceiptNumber("B001/25-26/00001");
        original.setReceiptDate(LocalDate.of(2026, 2, 20));
        original.setAmount(new BigDecimal("100.00"));
        original.setMode(PaymentMode.CASH);
        original.setCollectedBy(5L);
        when(receiptRepo.findById(10L)).thenReturn(Optional.of(original));

        BusinessLoanInstallment i1 = inst(1L, 1, LocalDate.of(2026, 3, 1), "100.00", "0.00", "100.00",
            InstallmentStatus.PAID, LocalDate.of(2026, 2, 20));
        when(allocRepo.findByReceiptId(10L)).thenReturn(List.of(instAlloc(10L, 1L, AllocationKind.PRINCIPAL, "100.00")));
        when(instRepo.findAllById(any())).thenReturn(List.of(i1));
        when(instRepo.findByLoanIdAndStatusNotOrderBySeqNo(1L, InstallmentStatus.PAID))
            .thenReturn(List.of(i1));

        BusinessJournalEntry origEntry = new BusinessJournalEntry();
        origEntry.setId(300L);
        when(entryRepo.findBySourceTableAndSourceIdAndEntryType("loan_receipt", 10L, JournalEntryType.RECEIPT))
            .thenReturn(Optional.of(origEntry));
        when(numberGenerator.next(NumberKind.RECEIPT, LoanType.BUSINESS, 1L, today))
            .thenReturn("B001/25-26/00009");

        doAnswer(inv -> {
            BusinessLoanReceipt r = inv.getArgument(0);
            assertThat(JobActor.get()).contains(SystemUser.ID);
            r.setId(99L);
            return r;
        }).when(receiptRepo).saveAndFlush(any());

        assertThat(JobActor.get()).isEmpty();
        ReversalResult res = service.replay(LoanType.BUSINESS, 10L, today, "Legacy reversal", "LEG-REV-42");
        assertThat(JobActor.get()).isEmpty();
        assertThat(res.reversalReceiptId()).isEqualTo(99L);

        ArgumentCaptor<BusinessLoanReceipt> rcptCap = ArgumentCaptor.forClass(BusinessLoanReceipt.class);
        verify(receiptRepo).saveAndFlush(rcptCap.capture());
        BusinessLoanReceipt rev = rcptCap.getValue();
        assertThat(rev.getMigratedFrom()).isEqualTo("LEG-REV-42");
        assertThat(rev.getRequestId()).isEqualTo("MIG-REV-LEG-REV-42");
        assertThat(rev.getRecordedBy()).isEqualTo(SystemUser.ID);

        ArgumentCaptor<ReceiptReversed> evCap = ArgumentCaptor.forClass(ReceiptReversed.class);
        verify(eventPublisher).publishEvent(evCap.capture());
        ReceiptReversed ev = evCap.getValue();
        AuditLogService auditLogService = mock(AuditLogService.class);
        new ReversalAuditListener(auditLogService).onReceiptReversed(ev);
        ArgumentCaptor<AuditEvent> auditCap = ArgumentCaptor.forClass(AuditEvent.class);
        verify(auditLogService).record(auditCap.capture());
        assertThat(auditCap.getValue().reason()).isEqualTo("Legacy reversal");
    }

    @Test
    void replayRefusesAReversedReceiptOrAReversingReceipt() {
        BusinessLoanAccount loan = new BusinessLoanAccount();
        loan.setId(1L);
        loan.setBranchId(1L);
        loan.setStatus(LoanStatus.ACTIVE);
        when(accountRepo.lockById(1L)).thenReturn(Optional.of(loan));

        BusinessLoanReceipt reversed = new BusinessLoanReceipt();
        reversed.setId(10L);
        reversed.setLoanId(1L);
        when(receiptRepo.findById(10L)).thenReturn(Optional.of(reversed));
        when(receiptRepo.existsByReversesReceiptId(10L)).thenReturn(true);

        assertThatThrownBy(() -> service.replay(LoanType.BUSINESS, 10L, today, "Legacy reversal", "LEG-REV-1"))
            .isInstanceOf(ConflictException.class)
            .extracting("code").isEqualTo("RECEIPT_ALREADY_REVERSED");

        BusinessLoanReceipt reversing = new BusinessLoanReceipt();
        reversing.setId(11L);
        reversing.setLoanId(1L);
        reversing.setReversesReceiptId(10L);
        when(receiptRepo.findById(11L)).thenReturn(Optional.of(reversing));

        assertThatThrownBy(() -> service.replay(LoanType.BUSINESS, 11L, today, "Legacy reversal", "LEG-REV-2"))
            .isInstanceOf(ConflictException.class)
            .extracting("code").isEqualTo("RECEIPT_IS_REVERSAL");

        verify(receiptRepo, never()).saveAndFlush(any());
        assertThat(JobActor.get()).isEmpty();
    }

    private static BusinessLoanInstallment inst(
        Long id, int seq, LocalDate due, String pDue, String iDue, String paid,
        InstallmentStatus status, LocalDate paidOn
    ) {
        BusinessLoanInstallment i = new BusinessLoanInstallment();
        i.setId(id);
        i.setSeqNo(seq);
        i.setDueDate(due);
        i.setPrincipalDue(new BigDecimal(pDue));
        i.setInterestDue(new BigDecimal(iDue));
        i.setAmountDue(new BigDecimal(pDue).add(new BigDecimal(iDue)));
        i.setPaidAmount(new BigDecimal(paid));
        i.setStatus(status);
        i.setPaidOn(paidOn);
        return i;
    }

    private static BusinessLoanAllocation chargeAlloc(Long receiptId, Long chargeId, String amt) {
        BusinessLoanAllocation a = new BusinessLoanAllocation();
        a.setReceiptId(receiptId);
        a.setChargeId(chargeId);
        a.setKind(AllocationKind.PENALTY);
        a.setAmount(new BigDecimal(amt));
        return a;
    }

    private static BusinessLoanAllocation instAlloc(Long receiptId, Long instId, AllocationKind kind, String amt) {
        BusinessLoanAllocation a = new BusinessLoanAllocation();
        a.setReceiptId(receiptId);
        a.setInstallmentId(instId);
        a.setKind(kind);
        a.setAmount(new BigDecimal(amt));
        return a;
    }
}
