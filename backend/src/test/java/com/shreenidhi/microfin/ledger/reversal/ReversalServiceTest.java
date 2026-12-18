package com.shreenidhi.microfin.ledger.reversal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ConflictException;
import com.shreenidhi.microfin.common.error.ForbiddenException;
import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.core.audit.AuditEvent;
import com.shreenidhi.microfin.core.audit.AuditLogService;
import com.shreenidhi.microfin.core.identity.StaffReadService;
import com.shreenidhi.microfin.core.masters.BranchReadService;
import com.shreenidhi.microfin.core.settings.AppSettings;
import com.shreenidhi.microfin.ledger.LedgerRepositories;
import com.shreenidhi.microfin.ledger.LedgerRepositorySet;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.domain.PaymentMode;
import com.shreenidhi.microfin.ledger.domain.ReversalKind;
import com.shreenidhi.microfin.ledger.domain.ReversalStatus;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccount;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccountRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAllocationRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanChargeRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanReceipt;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanReceiptRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessReversalRequest;
import com.shreenidhi.microfin.ledger.domain.business.BusinessReversalRequestRepository;
import com.shreenidhi.microfin.ledger.posting.CompositeLoanOwnership;
import com.shreenidhi.microfin.ledger.posting.ReceiptReversed;
import com.shreenidhi.microfin.ledger.posting.ReversalPostingService;
import com.shreenidhi.microfin.ledger.posting.ReversalResult;
import com.shreenidhi.microfin.ledger.reversal.api.ReversalRequestDto;
import com.shreenidhi.microfin.ledger.reversal.api.ReversalRow;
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
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

class ReversalServiceTest {

    private BusinessLoanAccountRepository accountRepo;
    private BusinessLoanReceiptRepository receiptRepo;
    private BusinessReversalRequestRepository requestRepo;
    private ReversalPostingService reversalPostingService;
    private AuditLogService auditLogService;
    private LedgerRepositories repos;
    private StaffReadService staffRead;
    private BranchReadService branchRead;
    private CompositeLoanOwnership loanOwnership;
    private Clock clock;
    private ReversalService service;

    @BeforeEach
    void setUp() {
        accountRepo = mock(BusinessLoanAccountRepository.class);
        receiptRepo = mock(BusinessLoanReceiptRepository.class);
        requestRepo = mock(BusinessReversalRequestRepository.class);
        reversalPostingService = mock(ReversalPostingService.class);
        auditLogService = mock(AuditLogService.class);

        LedgerRepositorySet set = new LedgerRepositorySet(
            accountRepo, null, mock(BusinessLoanChargeRepository.class), receiptRepo,
            mock(BusinessLoanAllocationRepository.class), null, null, null, null, requestRepo);
        repos = mock(LedgerRepositories.class);
        when(repos.forType(LoanType.BUSINESS)).thenReturn(set);

        AppSettings appSettings = mock(AppSettings.class);
        when(appSettings.getLong(any())).thenReturn(0L);
        staffRead = mock(StaffReadService.class);
        when(staffRead.displayNames(any())).thenReturn(Map.of(11L, "Maker", 12L, "Checker"));
        branchRead = mock(BranchReadService.class);
        when(branchRead.nameOf(anyLong())).thenReturn(Optional.of("Main"));

        TransactionTemplate txTemplate = mock(TransactionTemplate.class);
        when(txTemplate.execute(any())).thenAnswer(inv -> {
            @SuppressWarnings("unchecked")
            TransactionCallback<Object> cb = inv.getArgument(0);
            return cb.doInTransaction(null);
        });

        loanOwnership = new CompositeLoanOwnership(List.of());
        clock = Clock.fixed(Instant.parse("2026-02-22T05:00:00Z"), ZoneId.of("Asia/Kolkata"));
        service = new ReversalService(
            repos,
            loanOwnership,
            new ReversalSettings(appSettings),
            reversalPostingService,
            auditLogService,
            staffRead,
            branchRead,
            txTemplate,
            clock
        );
    }

    @Test // U7
    void makerChecker() {
        BusinessLoanAccount loan = new BusinessLoanAccount();
        loan.setId(1L);
        loan.setLoanNumber("BL-1");
        loan.setBranchId(1L);
        loan.setStatus(LoanStatus.ACTIVE);

        BusinessLoanReceipt rcpt = new BusinessLoanReceipt();
        rcpt.setId(10L);
        rcpt.setLoanId(1L);
        rcpt.setReceiptNumber("B001/25-26/00001");
        rcpt.setReceiptDate(LocalDate.of(2026, 2, 20));
        rcpt.setAmount(new BigDecimal("100.00"));
        rcpt.setMode(PaymentMode.CASH);

        BusinessReversalRequest req = new BusinessReversalRequest();
        req.setId(5L);
        req.setLoanId(1L);
        req.setReceiptId(10L);
        req.setKind(ReversalKind.CORRECTION);
        req.setStatus(ReversalStatus.PENDING);
        req.setReason("Wrong loan posted");
        req.setRequestedBy(11L);
        req.setRequestedAt(LocalDateTime.of(2026, 2, 21, 10, 0));

        when(requestRepo.findLoanIdById(5L)).thenReturn(Optional.of(1L));
        when(requestRepo.lockById(5L)).thenReturn(Optional.of(req));
        when(accountRepo.lockById(1L)).thenReturn(Optional.of(loan));
        when(receiptRepo.findById(10L)).thenReturn(Optional.of(rcpt));
        when(requestRepo.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));

        CurrentUser branchSelfUser = user(11L, Map.of(
            ReversalPermissions.COLLECTION_REVERSAL_REQUEST, DataScope.ALL,
            ReversalPermissions.COLLECTION_REVERSAL_APPROVE, DataScope.BRANCH
        ));
        assertThatThrownBy(() -> service.approve(5L, "ok", branchSelfUser))
            .isInstanceOf(ForbiddenException.class)
            .extracting(e -> ((ForbiddenException) e).getCode())
            .isEqualTo("REVERSAL_SELF_APPROVAL");

        CurrentUser allSelfUser = user(11L, Map.of(
            ReversalPermissions.COLLECTION_REVERSAL_REQUEST, DataScope.ALL,
            ReversalPermissions.COLLECTION_REVERSAL_APPROVE, DataScope.ALL
        ));
        when(reversalPostingService.post(any(), any(), any(), any(), anyLong()))
            .thenReturn(new ReversalResult(20L, "B001/25-26/00002", 30L, null, null, new BigDecimal("500.00")));
        ReversalRow approved = service.approve(5L, "Double entry", allSelfUser);
        assertThat(approved.status()).isEqualTo(ReversalStatus.APPROVED);
        assertThat(approved.decisionNote()).isEqualTo("SELF-APPROVED: Double entry");
        assertThat(approved.selfApproved()).isTrue();

        ReversalAuditListener auditListener = new ReversalAuditListener(auditLogService);
        auditListener.onReceiptReversed(new ReceiptReversed(
            LoanType.BUSINESS, 1L, 5L, ReversalKind.CORRECTION, 10L, "B001/25-26/00001",
            20L, "B001/25-26/00002", new BigDecimal("-100.00"), null, null,
            11L, 11L, "Wrong loan posted"));
        ArgumentCaptor<AuditEvent> evCap = ArgumentCaptor.forClass(AuditEvent.class);
        verify(auditLogService, org.mockito.Mockito.atLeastOnce()).record(evCap.capture());
        AuditEvent reverseAudit = evCap.getAllValues().get(evCap.getAllValues().size() - 1);
        assertThat(reverseAudit.reason()).startsWith("SELF-APPROVED");

        assertThatThrownBy(() -> service.approve(5L, "again", allSelfUser))
            .isInstanceOf(ConflictException.class)
            .extracting(e -> ((ConflictException) e).getCode())
            .isEqualTo("REVERSAL_NOT_PENDING");

        req.setStatus(ReversalStatus.PENDING);
        CurrentUser checker = user(12L, Map.of(
            ReversalPermissions.COLLECTION_REVERSAL_APPROVE, DataScope.ALL
        ));
        assertThatThrownBy(() -> service.reject(5L, "too short", checker))
            .isInstanceOf(ReversalException.class)
            .extracting(e -> ((ReversalException) e).getCode())
            .isEqualTo("DECISION_NOTE_REQUIRED");

        CurrentUser otherMaker = user(99L, Map.of(
            ReversalPermissions.COLLECTION_REVERSAL_REQUEST, DataScope.ALL
        ));
        assertThatThrownBy(() -> service.cancel(5L, otherMaker))
            .isInstanceOf(ForbiddenException.class);
    }

    @Test // U8
    void reason() {
        BusinessLoanAccount loan = new BusinessLoanAccount();
        loan.setId(1L);
        loan.setBranchId(1L);
        loan.setStatus(LoanStatus.ACTIVE);
        BusinessLoanReceipt rcpt = new BusinessLoanReceipt();
        rcpt.setId(10L);
        rcpt.setLoanId(1L);
        rcpt.setReceiptDate(LocalDate.of(2026, 2, 20));
        rcpt.setMode(PaymentMode.CASH);

        when(receiptRepo.findById(10L)).thenReturn(Optional.of(rcpt));
        when(accountRepo.lockById(1L)).thenReturn(Optional.of(loan));

        CurrentUser maker = user(11L, Map.of(ReversalPermissions.COLLECTION_REVERSAL_REQUEST, DataScope.ALL));
        assertThatThrownBy(() -> service.request(10L, new ReversalRequestDto(ReversalKind.CORRECTION, "123456789"), maker))
            .isInstanceOf(ReversalException.class)
            .extracting(e -> ((ReversalException) e).getCode())
            .isEqualTo("REVERSAL_REASON_REQUIRED");

        assertThatThrownBy(() -> service.request(10L, new ReversalRequestDto(ReversalKind.CORRECTION, "x".repeat(501)), maker))
            .isInstanceOf(ReversalException.class)
            .extracting(e -> ((ReversalException) e).getCode())
            .isEqualTo("REVERSAL_REASON_REQUIRED");
    }

    @Test
    void cancelOutOfScopeReturnsNotFound() {
        BusinessLoanAccount otherBranchLoan = new BusinessLoanAccount();
        otherBranchLoan.setId(2L);
        otherBranchLoan.setBranchId(99L);
        otherBranchLoan.setStatus(LoanStatus.ACTIVE);
        when(requestRepo.findLoanIdById(55L)).thenReturn(Optional.of(2L));
        when(accountRepo.lockById(2L)).thenReturn(Optional.of(otherBranchLoan));

        CurrentUser branchMaker = user(11L, Map.of(ReversalPermissions.COLLECTION_REVERSAL_REQUEST, DataScope.BRANCH));
        assertThatThrownBy(() -> service.cancel(55L, branchMaker))
            .isInstanceOf(NotFoundException.class);
    }

    @Test
    void optionsForAndToRowRespectScopeAndPerKindWindows() {
        AppSettings settings = mock(AppSettings.class);
        when(settings.getLong(ReversalSettings.REVERSAL_WINDOW_DAYS)).thenReturn(0L);
        when(settings.getLong(ReversalSettings.BOUNCE_WINDOW_DAYS)).thenReturn(30L);
        ReversalSettings reversalSettings = new ReversalSettings(settings);

        BusinessLoanAccount otherBranchLoan = new BusinessLoanAccount();
        otherBranchLoan.setId(2L);
        otherBranchLoan.setBranchId(99L);
        otherBranchLoan.setStatus(LoanStatus.ACTIVE);

        BusinessLoanReceipt cheque = new BusinessLoanReceipt();
        cheque.setId(10L);
        cheque.setLoanId(2L);
        cheque.setReceiptDate(LocalDate.of(2026, 2, 20));
        cheque.setAmount(new BigDecimal("1000.00"));
        cheque.setMode(PaymentMode.CHEQUE);

        ReversalQueryService queryService = new ReversalQueryService(
            repos, staffRead, branchRead, loanOwnership, reversalSettings, clock);

        CurrentUser branchUser = user(12L, Map.of(
            ReversalPermissions.COLLECTION_REVERSAL_REQUEST, DataScope.BRANCH,
            ReversalPermissions.COLLECTION_REVERSAL_APPROVE, DataScope.BRANCH
        ));
        var outOfScopeOpts = queryService.optionsFor(LoanType.BUSINESS, cheque, otherBranchLoan, branchUser);
        assertThat(outOfScopeOpts.canRequest()).isFalse();
        assertThat(outOfScopeOpts.canReportBounce()).isFalse();

        BusinessLoanAccount ownBranchLoan = new BusinessLoanAccount();
        ownBranchLoan.setId(1L);
        ownBranchLoan.setBranchId(1L);
        ownBranchLoan.setStatus(LoanStatus.ACTIVE);
        cheque.setLoanId(1L);
        var inScopeOpts = queryService.optionsFor(LoanType.BUSINESS, cheque, ownBranchLoan, branchUser);
        assertThat(inScopeOpts.canRequest()).isTrue();
        assertThat(inScopeOpts.canReportBounce()).isTrue();
        assertThat(inScopeOpts.windowEndsOn()).isNull();
        assertThat(inScopeOpts.bounceWindowEndsOn()).isEqualTo(LocalDate.of(2026, 3, 22));

        BusinessReversalRequest req = new BusinessReversalRequest();
        req.setId(5L);
        req.setLoanId(2L);
        req.setReceiptId(10L);
        req.setKind(ReversalKind.CORRECTION);
        req.setStatus(ReversalStatus.PENDING);
        req.setRequestedBy(11L);

        boolean approveInScope = ReversalQueryService.isLoanInScope(
            branchUser, ReversalPermissions.COLLECTION_REVERSAL_APPROVE, LoanType.BUSINESS,
            otherBranchLoan, LocalDate.of(2026, 2, 22), loanOwnership);
        assertThat(approveInScope).isFalse();
        ReversalRow row = ReversalQueryService.toRow(
            req, otherBranchLoan, cheque, null, null, "Other", Map.of(11L, "Maker"), branchUser, approveInScope);
        assertThat(row.canDecide()).isFalse();
    }

    private static CurrentUser user(Long id, Map<String, DataScope> actions) {
        return new CurrentUser(id, "user" + id, "User " + id, LoanType.BUSINESS, Set.of(1L), actions);
    }
}
