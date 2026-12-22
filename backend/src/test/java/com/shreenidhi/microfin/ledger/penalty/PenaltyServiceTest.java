package com.shreenidhi.microfin.ledger.penalty;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ConflictException;
import com.shreenidhi.microfin.common.error.ForbiddenException;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.core.accounts.api.AccountCode;
import com.shreenidhi.microfin.core.identity.StaffReadService;
import com.shreenidhi.microfin.core.products.ProductCatalog;
import com.shreenidhi.microfin.ledger.LedgerRepositorySet;
import com.shreenidhi.microfin.ledger.domain.ChargeType;
import com.shreenidhi.microfin.ledger.domain.Direction;
import com.shreenidhi.microfin.ledger.domain.JournalEntryType;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.domain.business.BusinessJournalEntry;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccount;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccountRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanCharge;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanChargeRepository;
import com.shreenidhi.microfin.ledger.journal.JournalEntryRequest;
import com.shreenidhi.microfin.ledger.journal.JournalService;
import com.shreenidhi.microfin.ledger.penalty.api.WaiveRequestDto;
import com.shreenidhi.microfin.ledger.penalty.api.WaiverResponse;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;

class PenaltyServiceTest {

    private PenaltyRepositories penaltyRepositories;
    private PenaltyQueryService penaltyQueryService;
    private JournalService journalService;
    private StaffReadService staffReadService;
    private ApplicationEventPublisher publisher;
    private BusinessLoanAccountRepository accountRepo;
    private BusinessLoanChargeRepository chargeRepo;
    private PenaltyService service;
    private CurrentUser user;

    @BeforeEach
    void setUp() {
        penaltyRepositories = mock(PenaltyRepositories.class);
        penaltyQueryService = mock(PenaltyQueryService.class);
        journalService = mock(JournalService.class);
        staffReadService = mock(StaffReadService.class);
        publisher = mock(ApplicationEventPublisher.class);
        accountRepo = mock(BusinessLoanAccountRepository.class);
        chargeRepo = mock(BusinessLoanChargeRepository.class);

        LedgerRepositorySet repos = new LedgerRepositorySet(
            accountRepo, null, chargeRepo, null, null, null, null, null, null, null);
        when(penaltyRepositories.forType(LoanType.BUSINESS)).thenReturn(repos);

        Clock clock = Clock.fixed(Instant.parse("2026-02-02T05:00:00Z"), ZoneId.of("Asia/Kolkata"));
        service = new PenaltyService(
            penaltyRepositories,
            new PenaltyPlanner(),
            penaltyQueryService,
            mock(ProductCatalog.class),
            journalService,
            staffReadService,
            publisher,
            clock
        );

        user = new CurrentUser(
            5L, "mgr", "Manager", LoanType.BUSINESS,
            Set.of(1L),
            Map.of(PenaltyPermissions.PENALTY_WAIVE, DataScope.ALL)
        );
    }

    @Test // U12
    void waiveRules() {
        BusinessLoanAccount loan = new BusinessLoanAccount();
        loan.setId(1L);
        loan.setStatus(LoanStatus.ACTIVE);
        when(accountRepo.lockById(1L)).thenReturn(Optional.of(loan));

        BusinessLoanCharge penalty = new BusinessLoanCharge();
        penalty.setId(10L);
        penalty.setLoanId(1L);
        penalty.setChargeType(ChargeType.PENALTY);
        penalty.setPeriodKey("2026-01");
        penalty.setAmount(new BigDecimal("500.00"));
        when(chargeRepo.findById(10L)).thenReturn(Optional.of(penalty));

        // 1. balance 0 -> PENALTY_NOT_OPEN
        when(chargeRepo.findByLoanIdOrderByChargedOnAscIdAsc(1L)).thenReturn(List.of(penalty));
        when(penaltyRepositories.paidByCharge(LoanType.BUSINESS, 1L))
            .thenReturn(Map.of(10L, new BigDecimal("500.00")));
        assertThatThrownBy(() -> service.waive(LoanType.BUSINESS, 1L, 10L, new WaiveRequestDto("Valid reason"), user))
            .isInstanceOf(ConflictException.class)
            .extracting("code").isEqualTo(PenaltyException.PENALTY_NOT_OPEN);

        // 2. limit 300, balance 500 -> WAIVE_LIMIT_EXCEEDED
        when(penaltyRepositories.paidByCharge(LoanType.BUSINESS, 1L)).thenReturn(Map.of());
        when(penaltyQueryService.waiveLimitOf(LoanType.BUSINESS, user)).thenReturn(new BigDecimal("300.00"));
        assertThatThrownBy(() -> service.waive(LoanType.BUSINESS, 1L, 10L, new WaiveRequestDto("Valid reason"), user))
            .isInstanceOf(ForbiddenException.class)
            .extracting("code").isEqualTo(PenaltyException.WAIVE_LIMIT_EXCEEDED);

        // 3. NULL limit, reason 3 chars -> WAIVE_REASON_REQUIRED
        when(penaltyQueryService.waiveLimitOf(LoanType.BUSINESS, user)).thenReturn(null);
        assertThatThrownBy(() -> service.waive(LoanType.BUSINESS, 1L, 10L, new WaiveRequestDto("abc"), user))
            .isInstanceOf(PenaltyException.class)
            .extracting("code").isEqualTo(PenaltyException.WAIVE_REASON_REQUIRED);

        // 4. NULL limit, valid reason -> WAIVER row + journal + event
        when(chargeRepo.saveAndFlush(any(BusinessLoanCharge.class))).thenAnswer(inv -> {
            BusinessLoanCharge saved = inv.getArgument(0);
            saved.setId(99L);
            return saved;
        });
        BusinessJournalEntry entry = new BusinessJournalEntry();
        entry.setId(77L);
        when(journalService.post(eq(LoanType.BUSINESS), any(JournalEntryRequest.class))).thenReturn(entry);
        when(staffReadService.displayNames(List.of(5L))).thenReturn(Map.of(5L, "Manager User"));

        WaiverResponse resp = service.waive(LoanType.BUSINESS, 1L, 10L, new WaiveRequestDto("  Customer hardship  "), user);
        assertThat(resp.waiverId()).isEqualTo(99L);
        assertThat(resp.amount()).isEqualByComparingTo("500.00");
        assertThat(resp.reason()).isEqualTo("Customer hardship");
        assertThat(resp.unpaidTotalAfter()).isEqualByComparingTo("0.00");

        ArgumentCaptor<BusinessLoanCharge> chargeCaptor = ArgumentCaptor.forClass(BusinessLoanCharge.class);
        verify(chargeRepo).saveAndFlush(chargeCaptor.capture());
        assertThat(chargeCaptor.getValue().getAmount()).isEqualByComparingTo("-500.00");
        assertThat(chargeCaptor.getValue().getReversesChargeId()).isEqualTo(10L);
        assertThat(chargeCaptor.getValue().getChargeType()).isEqualTo(ChargeType.WAIVER);

        ArgumentCaptor<JournalEntryRequest> jrCaptor = ArgumentCaptor.forClass(JournalEntryRequest.class);
        verify(journalService).post(eq(LoanType.BUSINESS), jrCaptor.capture());
        assertThat(jrCaptor.getValue().entryType()).isEqualTo(JournalEntryType.WAIVER);
        assertThat(jrCaptor.getValue().lines()).anySatisfy(l -> {
            assertThat(l.account()).isEqualTo(AccountCode.PENALTY_INCOME);
            assertThat(l.direction()).isEqualTo(Direction.DEBIT);
            assertThat(l.amount()).isEqualByComparingTo("500.00");
        });
        assertThat(jrCaptor.getValue().lines()).anySatisfy(l -> {
            assertThat(l.account()).isEqualTo(AccountCode.PENALTY_RECEIVABLE);
            assertThat(l.direction()).isEqualTo(Direction.CREDIT);
            assertThat(l.amount()).isEqualByComparingTo("500.00");
        });
        // the locking read is the first read of the loan (no plain findById before it: REPEATABLE READ snapshot)
        verify(accountRepo, never()).findById(any());
    }
}
