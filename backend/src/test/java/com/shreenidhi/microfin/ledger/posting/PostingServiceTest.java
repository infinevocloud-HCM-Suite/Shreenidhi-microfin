package com.shreenidhi.microfin.ledger.posting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ConflictException;
import com.shreenidhi.microfin.common.error.ForbiddenException;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.core.identity.StaffReadService;
import com.shreenidhi.microfin.core.masters.BranchReadService;
import com.shreenidhi.microfin.core.numbers.NumberGenerator;
import com.shreenidhi.microfin.core.numbers.domain.NumberKind;
import com.shreenidhi.microfin.core.products.ProductCatalog;
import com.shreenidhi.microfin.core.products.ProductCatalog.ProductTerms;
import com.shreenidhi.microfin.core.products.api.InterestMethod;
import com.shreenidhi.microfin.core.products.api.RateBasis;
import com.shreenidhi.microfin.core.products.api.RepaymentFrequency;
import com.shreenidhi.microfin.core.settings.LookupService;
import com.shreenidhi.microfin.core.settings.api.LookupValueDto;
import com.shreenidhi.microfin.ledger.LedgerRepositories;
import com.shreenidhi.microfin.ledger.LedgerRepositorySet;
import com.shreenidhi.microfin.ledger.domain.ChargeType;
import com.shreenidhi.microfin.ledger.domain.InstallmentStatus;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.domain.PaymentMode;
import com.shreenidhi.microfin.ledger.domain.ReceiptStatus;
import com.shreenidhi.microfin.ledger.domain.business.BusinessCashHandoverRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessJournalEntry;
import com.shreenidhi.microfin.ledger.domain.business.BusinessJournalEntryRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessJournalLineRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccount;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccountRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAllocationRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanCharge;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanChargeRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanInstallment;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanInstallmentRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanReceipt;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanReceiptRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanStatusHistoryRepository;
import com.shreenidhi.microfin.ledger.handover.CashLimitGuard;
import com.shreenidhi.microfin.ledger.journal.JournalService;
import com.shreenidhi.microfin.ledger.posting.api.ReceiptResponse;
import com.shreenidhi.microfin.ledger.schedule.ScheduleService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;

class PostingServiceTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 2, 20);
    private static final Clock FIXED_CLOCK =
        Clock.fixed(Instant.parse("2026-02-20T05:00:00Z"), ZoneId.of("Asia/Kolkata"));

    private BusinessLoanAccountRepository accountRepo;
    private BusinessLoanInstallmentRepository installmentRepo;
    private BusinessLoanChargeRepository chargeRepo;
    private BusinessLoanReceiptRepository receiptRepo;
    private BusinessLoanAllocationRepository allocationRepo;
    private BusinessJournalEntryRepository journalEntryRepo;
    private NumberGenerator numberGenerator;
    private JournalService journalService;
    private LookupService lookupService;
    private ProductCatalog productCatalog;
    private StaffReadService staffReadService;
    private BranchReadService branchReadService;
    private CashLimitGuard cashLimitGuard;
    private ApplicationEventPublisher eventPublisher;
    private PostingService postingService;

    @BeforeEach
    void setup() {
        accountRepo = mock(BusinessLoanAccountRepository.class);
        installmentRepo = mock(BusinessLoanInstallmentRepository.class);
        chargeRepo = mock(BusinessLoanChargeRepository.class);
        receiptRepo = mock(BusinessLoanReceiptRepository.class);
        allocationRepo = mock(BusinessLoanAllocationRepository.class);
        journalEntryRepo = mock(BusinessJournalEntryRepository.class);

        LedgerRepositorySet businessSet = new LedgerRepositorySet(
            accountRepo,
            installmentRepo,
            chargeRepo,
            receiptRepo,
            allocationRepo,
            mock(BusinessCashHandoverRepository.class),
            mock(BusinessLoanStatusHistoryRepository.class),
            journalEntryRepo,
            mock(BusinessJournalLineRepository.class),
            null
        );
        LedgerRepositories ledgerRepositories = mock(LedgerRepositories.class);
        lenient().when(ledgerRepositories.forType(LoanType.BUSINESS)).thenReturn(businessSet);

        numberGenerator = mock(NumberGenerator.class);
        journalService = mock(JournalService.class);
        lookupService = mock(LookupService.class);
        productCatalog = mock(ProductCatalog.class);
        staffReadService = mock(StaffReadService.class);
        branchReadService = mock(BranchReadService.class);
        cashLimitGuard = mock(CashLimitGuard.class);
        eventPublisher = mock(ApplicationEventPublisher.class);

        lenient().when(lookupService.exists("PAYMENT_MODE", "CASH")).thenReturn(true);
        lenient().when(lookupService.exists("PAYMENT_MODE", "UPI")).thenReturn(true);
        lenient().when(lookupService.exists("PAYMENT_MODE", "GOLD")).thenReturn(false);
        lenient().when(lookupService.values("PAYMENT_MODE", true)).thenReturn(List.of(
            new LookupValueDto(1L, "CASH", "Cash", 1, true, 0L),
            new LookupValueDto(2L, "UPI", "UPI", 2, true, 0L)
        ));
        lenient().when(branchReadService.nameOf(1L)).thenReturn(Optional.of("Main Branch"));
        lenient().when(staffReadService.displayNames(any())).thenReturn(Map.of(5L, "Agent Five", 9L, "Staff Nine"));

        postingService = new PostingService(
            ledgerRepositories,
            numberGenerator,
            journalService,
            lookupService,
            productCatalog,
            staffReadService,
            branchReadService,
            new NoBorrowerNamePort(),
            new CompositeLoanOwnership(java.util.List.of()),
            cashLimitGuard,
            new ReferenceResolver(),
            mock(ScheduleService.class),
            eventPublisher,
            FIXED_CLOCK
        );
    }

    @Test // U8
    void validation() {
        BusinessLoanAccount loan = openLoan(10L, LoanStatus.ACTIVE);
        when(accountRepo.lockById(10L)).thenReturn(Optional.of(loan));
        CurrentUser user = userWith(CollectionPermissions.COLLECTION_RECORD);

        assertThatThrownBy(() -> postingService.postReceipt(
            cmd(10L, "req-12345678", BigDecimal.ZERO, "CASH", null, false, null, null, null), user))
            .isInstanceOf(PostingException.class)
            .hasFieldOrPropertyWithValue("code", "AMOUNT_INVALID");

        assertThatThrownBy(() -> postingService.postReceipt(
            cmd(10L, "req-12345678", new BigDecimal("100.001"), "CASH", null, false, null, null, null), user))
            .isInstanceOf(PostingException.class)
            .hasFieldOrPropertyWithValue("code", "AMOUNT_INVALID");

        assertThatThrownBy(() -> postingService.postReceipt(
            cmd(10L, "req-12345678", new BigDecimal("100.00"), "GOLD", null, false, null, null, null), user))
            .isInstanceOf(PostingException.class)
            .hasFieldOrPropertyWithValue("code", "MODE_INVALID");

        assertThatThrownBy(() -> postingService.postReceipt(
            cmd(10L, "req-12345678", new BigDecimal("100.00"), "UPI", "   ", false, null, null, null), user))
            .isInstanceOf(PostingException.class)
            .hasFieldOrPropertyWithValue("code", "REFERENCE_REQUIRED");

        assertThatThrownBy(() -> postingService.postReceipt(
            cmd(10L, "req-12345678", new BigDecimal("100.00"), "CASH", null, false, TODAY.plusDays(1), null, null), user))
            .isInstanceOf(PostingException.class)
            .hasFieldOrPropertyWithValue("code", "DATE_IN_FUTURE");

        assertThatThrownBy(() -> postingService.postReceipt(
            cmd(10L, "req-12345678", new BigDecimal("100.00"), "CASH", null, false, LocalDate.of(2025, 12, 31), null, null), user))
            .isInstanceOf(PostingException.class)
            .hasFieldOrPropertyWithValue("code", "DATE_BEFORE_DISBURSEMENT");

        BusinessLoanAccount closedLoan = openLoan(11L, LoanStatus.CLOSED);
        when(accountRepo.lockById(11L)).thenReturn(Optional.of(closedLoan));
        assertThatThrownBy(() -> postingService.postReceipt(
            cmd(11L, "req-12345678", new BigDecimal("100.00"), "CASH", null, false, null, null, null), user))
            .isInstanceOf(ConflictException.class)
            .hasFieldOrPropertyWithValue("code", "LOAN_NOT_OPEN");
    }

    @Test // U9
    void backdating() {
        BusinessLoanAccount loan = openLoan(10L, LoanStatus.ACTIVE);
        when(accountRepo.lockById(10L)).thenReturn(Optional.of(loan));
        LocalDate yesterday = TODAY.minusDays(1);

        CurrentUser noBackdate = userWith(CollectionPermissions.COLLECTION_RECORD);
        assertThatThrownBy(() -> postingService.postReceipt(
            cmd(10L, "req-12345678", new BigDecimal("100.00"), "CASH", null, false, yesterday, "Field delay", null),
            noBackdate))
            .isInstanceOf(ForbiddenException.class);

        CurrentUser canBackdate = userWith(CollectionPermissions.COLLECTION_RECORD, CollectionPermissions.COLLECTION_BACKDATE);
        when(productCatalog.termsOf(1L)).thenReturn(productTerms(0));
        assertThatThrownBy(() -> postingService.postReceipt(
            cmd(10L, "req-12345678", new BigDecimal("100.00"), "CASH", null, false, yesterday, "Field delay", null),
            canBackdate))
            .isInstanceOf(PostingException.class)
            .hasFieldOrPropertyWithValue("code", "RECEIPT_BACKDATED_TOO_FAR");

        when(productCatalog.termsOf(1L)).thenReturn(productTerms(3));
        assertThatThrownBy(() -> postingService.postReceipt(
            cmd(10L, "req-12345678", new BigDecimal("100.00"), "CASH", null, false, yesterday, "  ", null),
            canBackdate))
            .isInstanceOf(PostingException.class)
            .hasFieldOrPropertyWithValue("code", "BACKDATE_REASON_REQUIRED");

        stubSuccessfulPost(loan);
        ReceiptResponse res = postingService.postReceipt(
            cmd(10L, "req-12345678", new BigDecimal("100.00"), "CASH", null, false, yesterday, "Network outage at site", null),
            canBackdate);
        assertThat(res.receiptDate()).isEqualTo(yesterday);

        ArgumentCaptor<ReceiptPosted> eventCaptor = ArgumentCaptor.forClass(ReceiptPosted.class);
        verify(eventPublisher).publishEvent(eventCaptor.capture());
        assertThat(eventCaptor.getValue().backdatedDays()).isEqualTo(1);
        assertThat(eventCaptor.getValue().backdateReason()).isEqualTo("Network outage at site");

        // Verify listener constructs the expected audit reason
        var auditLogService = mock(com.shreenidhi.microfin.core.audit.AuditLogService.class);
        new ReceiptAuditListener(auditLogService).onReceiptPosted(eventCaptor.getValue());
        var auditCaptor = ArgumentCaptor.forClass(com.shreenidhi.microfin.core.audit.AuditEvent.class);
        verify(auditLogService).record(auditCaptor.capture());
        assertThat(auditCaptor.getValue().reason()).isEqualTo("BACKDATED 1 days: Network outage at site");
    }

    @Test // U10
    void collectedBy() {
        BusinessLoanAccount loan = openLoan(10L, LoanStatus.ACTIVE);
        when(accountRepo.lockById(10L)).thenReturn(Optional.of(loan));

        CurrentUser noOther = userWith(CollectionPermissions.COLLECTION_RECORD);
        assertThatThrownBy(() -> postingService.postReceipt(
            cmd(10L, "req-12345678", new BigDecimal("100.00"), "CASH", null, false, null, null, 9L), noOther))
            .isInstanceOf(ForbiddenException.class);

        CurrentUser canOther = userWith(CollectionPermissions.COLLECTION_RECORD, CollectionPermissions.COLLECTION_RECORD_FOR_OTHER);
        when(staffReadService.isActiveInBranch(9L, 1L)).thenReturn(false);
        assertThatThrownBy(() -> postingService.postReceipt(
            cmd(10L, "req-12345678", new BigDecimal("100.00"), "CASH", null, false, null, null, 9L), canOther))
            .isInstanceOf(PostingException.class)
            .hasFieldOrPropertyWithValue("code", "COLLECTOR_INVALID");

        when(staffReadService.isActiveInBranch(9L, 1L)).thenReturn(true);
        stubSuccessfulPost(loan);
        ReceiptResponse res = postingService.postReceipt(
            cmd(10L, "req-12345678", new BigDecimal("100.00"), "CASH", null, false, null, null, 9L), canOther);
        assertThat(res.collectedBy()).isEqualTo(9L);
        assertThat(res.recordedBy()).isEqualTo(5L);
    }

    @Test // U11
    void requestIdReplay() {
        BusinessLoanAccount loan = openLoan(10L, LoanStatus.ACTIVE);
        when(accountRepo.lockById(10L)).thenReturn(Optional.of(loan));

        BusinessLoanReceipt existing = new BusinessLoanReceipt();
        existing.setId(77L);
        existing.setLoanId(10L);
        existing.setReceiptNumber("B001/25-26/00001");
        existing.setRequestId("req-12345678");
        existing.setReceiptDate(TODAY);
        existing.setAmount(new BigDecimal("100.00"));
        existing.setMode(PaymentMode.CASH);
        existing.setCollectedBy(5L);
        existing.setRecordedBy(5L);
        existing.setRecordedAt(LocalDateTime.of(2026, 2, 20, 10, 30));
        existing.setStatus(ReceiptStatus.POSTED);
        existing.setOutstandingAfter(new BigDecimal("950.00"));
        existing.setInstalmentDueAfter(new BigDecimal("250.00"));
        existing.setChargesDueAfter(new BigDecimal("0.00"));
        when(receiptRepo.findByLoanIdAndRequestId(10L, "req-12345678")).thenReturn(Optional.of(existing));
        when(allocationRepo.findByReceiptId(77L)).thenReturn(List.of());
        BusinessJournalEntry entry = new BusinessJournalEntry();
        entry.setId(501L);
        when(journalEntryRepo.findBySourceTableAndSourceIdAndEntryType(eq("loan_receipt"), eq(77L), any()))
            .thenReturn(Optional.of(entry));

        CurrentUser user = userWith(CollectionPermissions.COLLECTION_RECORD);
        ReceiptResponse replayed = postingService.postReceipt(
            cmd(10L, "req-12345678", new BigDecimal("100.0"), "CASH", null, false, null, null, null), user);
        assertThat(replayed.replayed()).isTrue();
        assertThat(replayed.id()).isEqualTo(77L);
        assertThat(replayed.outstandingAfter()).isEqualByComparingTo("950.00");
        assertThat(replayed.instalmentDueAfter()).isEqualByComparingTo("250.00");
        assertThat(replayed.chargesDueAfter()).isEqualByComparingTo("0.00");
        verify(receiptRepo, never()).saveAndFlush(any());
        verify(journalService, never()).postReceipt(any(), any(), any(), any());

        assertThatThrownBy(() -> postingService.postReceipt(
            cmd(10L, "req-12345678", new BigDecimal("200.00"), "CASH", null, false, null, null, null), user))
            .isInstanceOf(ConflictException.class)
            .hasFieldOrPropertyWithValue("code", "REQUEST_ID_REUSED");
    }

    @Test // U12
    void caps() {
        BusinessLoanAccount loan = openLoan(10L, LoanStatus.ACTIVE);
        when(accountRepo.lockById(10L)).thenReturn(Optional.of(loan));

        BusinessLoanInstallment inst = new BusinessLoanInstallment();
        inst.setId(1L);
        inst.setLoanId(10L);
        inst.setSeqNo(1);
        inst.setDueDate(TODAY);
        inst.setPrincipalDue(new BigDecimal("250.00"));
        inst.setInterestDue(new BigDecimal("50.00"));
        inst.setAmountDue(new BigDecimal("300.00"));
        inst.setPaidAmount(BigDecimal.ZERO);
        inst.setStatus(InstallmentStatus.PENDING);

        BusinessLoanCharge penalty = new BusinessLoanCharge();
        penalty.setId(2L);
        penalty.setLoanId(10L);
        penalty.setChargeType(ChargeType.PENALTY);
        penalty.setAmount(new BigDecimal("50.00"));
        penalty.setChargedOn(TODAY.minusDays(1));

        when(installmentRepo.findByLoanIdAndStatusNotOrderBySeqNo(10L, InstallmentStatus.PAID))
            .thenReturn(List.of(inst));
        when(chargeRepo.findByLoanIdAndAmountGreaterThanOrderByChargedOnAscIdAsc(10L, BigDecimal.ZERO))
            .thenReturn(List.of(penalty));
        when(chargeRepo.findReversedChargeIds(10L)).thenReturn(List.of());
        when(allocationRepo.findByChargeIdIn(anyList())).thenReturn(List.of());

        CurrentUser user = userWith(CollectionPermissions.COLLECTION_RECORD);
        assertThatThrownBy(() -> postingService.postReceipt(
            cmd(10L, "req-12345678", new BigDecimal("351.00"), "CASH", null, false, null, null, null), user))
            .isInstanceOf(PostingException.class)
            .hasFieldOrPropertyWithValue("code", "AMOUNT_EXCEEDS_DUE");

        assertThatThrownBy(() -> postingService.postReceipt(
            cmd(10L, "req-12345678", new BigDecimal("100.00"), "CASH", null, true, null, null, null), user))
            .isInstanceOf(ForbiddenException.class);

        CurrentUser emiUser = userWith(CollectionPermissions.COLLECTION_RECORD, CollectionPermissions.COLLECTION_EMI_ONLY);
        assertThatThrownBy(() -> postingService.postReceipt(
            cmd(10L, "req-12345678", new BigDecimal("301.00"), "CASH", null, true, null, null, null), emiUser))
            .isInstanceOf(PostingException.class)
            .hasFieldOrPropertyWithValue("code", "EMI_ONLY_EXCEEDS_DUE");

        when(installmentRepo.findByLoanIdAndStatusNotOrderBySeqNo(10L, InstallmentStatus.PAID)).thenReturn(List.of());
        when(chargeRepo.findByLoanIdAndAmountGreaterThanOrderByChargedOnAscIdAsc(10L, BigDecimal.ZERO))
            .thenReturn(List.of());
        assertThatThrownBy(() -> postingService.postReceipt(
            cmd(10L, "req-12345678", new BigDecimal("10.00"), "CASH", null, false, null, null, null), user))
            .isInstanceOf(ConflictException.class)
            .hasFieldOrPropertyWithValue("code", "NOTHING_DUE");
    }

    private void stubSuccessfulPost(BusinessLoanAccount loan) {
        BusinessLoanInstallment inst = new BusinessLoanInstallment();
        inst.setId(1L);
        inst.setLoanId(loan.getId());
        inst.setSeqNo(1);
        inst.setDueDate(TODAY);
        inst.setPrincipalDue(new BigDecimal("250.00"));
        inst.setInterestDue(new BigDecimal("50.00"));
        inst.setAmountDue(new BigDecimal("300.00"));
        inst.setPaidAmount(BigDecimal.ZERO);
        inst.setStatus(InstallmentStatus.PENDING);

        when(installmentRepo.findByLoanIdAndStatusNotOrderBySeqNo(loan.getId(), InstallmentStatus.PAID))
            .thenReturn(List.of(inst));
        when(chargeRepo.findByLoanIdAndAmountGreaterThanOrderByChargedOnAscIdAsc(loan.getId(), BigDecimal.ZERO))
            .thenReturn(List.of());
        when(numberGenerator.next(eq(NumberKind.RECEIPT), eq(LoanType.BUSINESS), eq(1L), any()))
            .thenReturn("B001/25-26/00001");
        when(receiptRepo.saveAndFlush(any())).thenAnswer(inv -> {
            BusinessLoanReceipt r = inv.getArgument(0);
            r.setId(101L);
            return r;
        });
        when(allocationRepo.saveAll(anyList())).thenAnswer(inv -> inv.getArgument(0));
        BusinessJournalEntry entry = new BusinessJournalEntry();
        entry.setId(202L);
        when(journalService.postReceipt(eq(LoanType.BUSINESS), any(), any(), any())).thenReturn(entry);
    }

    private static BusinessLoanAccount openLoan(Long id, LoanStatus status) {
        BusinessLoanAccount loan = new BusinessLoanAccount();
        loan.setId(id);
        loan.setApplicationId(id);
        loan.setLoanNumber("B001/25-26/00001");
        loan.setBorrowerId(99L);
        loan.setBranchId(1L);
        loan.setProductId(1L);
        loan.setDisbursedOn(LocalDate.of(2026, 1, 15));
        loan.setStatus(status);
        return loan;
    }

    private static ProductTerms productTerms(int backdateLimitDays) {
        return new ProductTerms(
            1L, LoanType.BUSINESS, "BL-STD", "Business loan", new BigDecimal("1.5"), RateBasis.MONTHLY,
            InterestMethod.FLAT, Set.of(RepaymentFrequency.DAILY), new BigDecimal("1000"), new BigDecimal("300000"),
            new BigDecimal("5"), null, 0, 1, 90, backdateLimitDays, 1, false, false, true, true);
    }

    private static CurrentUser userWith(String... actions) {
        Map<String, DataScope> grants = new java.util.HashMap<>();
        for (String a : actions) {
            grants.put(a, DataScope.ALL);
        }
        return new CurrentUser(5L, "agent5", "Agent Five", LoanType.BUSINESS, Set.of(1L), grants);
    }

    private static ReceiptCommand cmd(
        Long loanId, String requestId, BigDecimal amount, String mode, String ref,
        boolean emiOnly, LocalDate receiptDate, String reason, Long collectedBy
    ) {
        return new ReceiptCommand(loanId, requestId, amount, mode, ref, emiOnly, receiptDate, reason, collectedBy, null, null);
    }
}
