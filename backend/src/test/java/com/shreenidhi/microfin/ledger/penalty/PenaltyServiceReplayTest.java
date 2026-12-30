package com.shreenidhi.microfin.ledger.penalty;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.core.accounts.api.AccountCode;
import com.shreenidhi.microfin.core.identity.StaffReadService;
import com.shreenidhi.microfin.core.products.ProductCatalog;
import com.shreenidhi.microfin.ledger.LedgerRepositorySet;
import com.shreenidhi.microfin.ledger.domain.ChargeType;
import com.shreenidhi.microfin.ledger.domain.Direction;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.domain.business.BusinessJournalEntry;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccount;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccountRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanCharge;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanChargeRepository;
import com.shreenidhi.microfin.ledger.domain.group.GroupJournalEntry;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanAccount;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanAccountRepository;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanCharge;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanChargeRepository;
import com.shreenidhi.microfin.ledger.journal.JournalEntryRequest;
import com.shreenidhi.microfin.ledger.journal.JournalService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;

/** Unit tests for {@link PenaltyService#replayCharge} and {@link PenaltyService#replayWaiver} (T-45 §11). */
class PenaltyServiceReplayTest {

    private PenaltyRepositories penaltyRepositories;
    private BusinessLoanAccountRepository accountRepo;
    private BusinessLoanChargeRepository chargeRepo;
    private JournalService journalService;
    private ApplicationEventPublisher publisher;
    private PenaltyService penaltyService;

    @BeforeEach
    void setUp() {
        penaltyRepositories = mock(PenaltyRepositories.class);
        accountRepo = mock(BusinessLoanAccountRepository.class);
        chargeRepo = mock(BusinessLoanChargeRepository.class);
        journalService = mock(JournalService.class);
        publisher = mock(ApplicationEventPublisher.class);
        Clock clock = Clock.fixed(Instant.parse("2026-06-01T06:00:00Z"), ZoneId.of("Asia/Kolkata"));

        LedgerRepositorySet repos = new LedgerRepositorySet(
            accountRepo, null, chargeRepo, null, null, null, null, null, null, null, null);
        when(penaltyRepositories.forType(LoanType.BUSINESS)).thenReturn(repos);

        BusinessLoanAccount loan = new BusinessLoanAccount();
        loan.setId(10L);
        loan.setStatus(LoanStatus.ACTIVE);
        when(accountRepo.lockById(10L)).thenReturn(Optional.of(loan));

        BusinessJournalEntry je = new BusinessJournalEntry();
        je.setId(99L);
        when(journalService.post(eq(LoanType.BUSINESS), any(JournalEntryRequest.class))).thenReturn(je);
        when(chargeRepo.saveAndFlush(any(BusinessLoanCharge.class))).thenAnswer(inv -> {
            BusinessLoanCharge c = inv.getArgument(0);
            if (c.getId() == null) {
                c.setId(c.getChargeType() == ChargeType.PENALTY ? 101L : 202L);
            }
            return c;
        });

        penaltyService = new PenaltyService(
            penaltyRepositories,
            mock(PenaltyPlanner.class),
            mock(PenaltyQueryService.class),
            mock(ProductCatalog.class),
            journalService,
            mock(StaffReadService.class),
            publisher,
            clock
        );
    }

    @Test
    void replayChargeWritesPenaltyWithLegacyDateAndPeriodAndPostsJournal() {
        when(chargeRepo.findByLoanIdOrderByChargedOnAscIdAsc(10L)).thenReturn(List.of());

        LocalDate chargedOn = LocalDate.of(2026, 2, 1);
        var saved = penaltyService.replayCharge(
            LoanType.BUSINESS,
            new MigrationPenaltyCommand(10L, new BigDecimal("100"), chargedOn, "2026-02", "Late instalment", "PEN-1")
        );

        assertThat(saved.getId()).isEqualTo(101L);
        assertThat(saved.getChargeType()).isEqualTo(ChargeType.PENALTY);
        assertThat(saved.getAmount()).isEqualByComparingTo("100.00");
        assertThat(saved.getChargedOn()).isEqualTo(chargedOn);
        assertThat(saved.getPeriodKey()).isEqualTo("2026-02");
        assertThat(saved.getReason()).contains("Late instalment").contains("[MIG:PEN-1]");

        ArgumentCaptor<JournalEntryRequest> jeCap = ArgumentCaptor.forClass(JournalEntryRequest.class);
        verify(journalService).post(eq(LoanType.BUSINESS), jeCap.capture());
        assertThat(jeCap.getValue().entryDate()).isEqualTo(chargedOn);
        assertThat(jeCap.getValue().lines()).anyMatch(
            l -> l.account() == AccountCode.PENALTY_RECEIVABLE && l.direction() == Direction.DEBIT);
        assertThat(jeCap.getValue().lines()).anyMatch(
            l -> l.account() == AccountCode.PENALTY_INCOME && l.direction() == Direction.CREDIT);
        verify(publisher).publishEvent(any(PenaltyCharged.class));
    }

    @Test
    void replayChargeIsIdempotentForSameLegacyId() {
        BusinessLoanCharge existing = new BusinessLoanCharge();
        existing.setId(101L);
        existing.setLoanId(10L);
        existing.setChargeType(ChargeType.PENALTY);
        existing.setPeriodKey("2026-02");
        existing.setAmount(new BigDecimal("100.00"));
        existing.setChargedOn(LocalDate.of(2026, 2, 1));
        existing.setReason("Late instalment [MIG:PEN-1]");
        when(chargeRepo.findByLoanIdOrderByChargedOnAscIdAsc(10L)).thenReturn(List.of(existing));

        var result = penaltyService.replayCharge(
            LoanType.BUSINESS,
            new MigrationPenaltyCommand(10L, new BigDecimal("100.00"), LocalDate.of(2026, 2, 1), "2026-02", "Late instalment", "PEN-1")
        );

        assertThat(result.getId()).isEqualTo(101L);
        verify(chargeRepo, never()).saveAndFlush(any());
        verify(journalService, never()).post(any(), any());
    }

    @Test
    void replayWaiverWritesNegativeWaiverWithLegacyDateAndPostsJournal() {
        BusinessLoanCharge penalty = new BusinessLoanCharge();
        penalty.setId(101L);
        penalty.setLoanId(10L);
        penalty.setChargeType(ChargeType.PENALTY);
        penalty.setPeriodKey("2026-03");
        penalty.setAmount(new BigDecimal("50.00"));
        penalty.setChargedOn(LocalDate.of(2026, 2, 2));
        penalty.setReason("Late [MIG:PEN-2]");
        when(chargeRepo.findByLoanIdOrderByChargedOnAscIdAsc(10L)).thenReturn(List.of(penalty));
        when(penaltyRepositories.paidByCharge(LoanType.BUSINESS, 10L)).thenReturn(Map.of());

        LocalDate waivedOn = LocalDate.of(2026, 2, 3);
        var waiver = penaltyService.replayWaiver(
            LoanType.BUSINESS,
            new MigrationWaiverCommand(10L, 101L, new BigDecimal("50.00"), waivedOn, "Waived", 7L, "PEN-2")
        );

        assertThat(waiver.getId()).isEqualTo(202L);
        assertThat(waiver.getChargeType()).isEqualTo(ChargeType.WAIVER);
        assertThat(waiver.getAmount()).isEqualByComparingTo("-50.00");
        assertThat(waiver.getReversesChargeId()).isEqualTo(101L);
        assertThat(waiver.getPeriodKey()).isEqualTo("2026-03");
        assertThat(waiver.getChargedOn()).isEqualTo(waivedOn);
        assertThat(waiver.getApprovedBy()).isEqualTo(7L);
        assertThat(waiver.getReason()).contains("Waived").contains("[MIG:PEN-2]");

        ArgumentCaptor<JournalEntryRequest> jeCap = ArgumentCaptor.forClass(JournalEntryRequest.class);
        verify(journalService, times(1)).post(eq(LoanType.BUSINESS), jeCap.capture());
        assertThat(jeCap.getValue().entryDate()).isEqualTo(waivedOn);
        assertThat(jeCap.getValue().lines()).anyMatch(
            l -> l.account() == AccountCode.PENALTY_INCOME && l.direction() == Direction.DEBIT);
        assertThat(jeCap.getValue().lines()).anyMatch(
            l -> l.account() == AccountCode.PENALTY_RECEIVABLE && l.direction() == Direction.CREDIT);
        verify(publisher).publishEvent(any(PenaltyWaived.class));
    }

    @Test
    void replayWaiverIsIdempotentForSameLegacyId() {
        BusinessLoanCharge existingWaiver = new BusinessLoanCharge();
        existingWaiver.setId(202L);
        existingWaiver.setLoanId(10L);
        existingWaiver.setChargeType(ChargeType.WAIVER);
        existingWaiver.setReversesChargeId(101L);
        existingWaiver.setAmount(new BigDecimal("-50.00"));
        existingWaiver.setChargedOn(LocalDate.of(2026, 2, 3));
        existingWaiver.setReason("Waived [MIG:PEN-2]");
        when(chargeRepo.findByLoanIdOrderByChargedOnAscIdAsc(10L)).thenReturn(List.of(existingWaiver));

        var result = penaltyService.replayWaiver(
            LoanType.BUSINESS,
            new MigrationWaiverCommand(10L, 101L, new BigDecimal("50.00"), LocalDate.of(2026, 2, 3), "Waived", 7L, "PEN-2")
        );

        assertThat(result.getId()).isEqualTo(202L);
        verify(chargeRepo, never()).saveAndFlush(any());
        verify(journalService, never()).post(any(), any());
    }

    @Test
    void replayChargeAndWaiverWorkForGroupLoans() {
        var groupAccountRepo = mock(GroupLoanAccountRepository.class);
        var groupChargeRepo = mock(GroupLoanChargeRepository.class);
        LedgerRepositorySet groupRepos = new LedgerRepositorySet(
            groupAccountRepo, null, groupChargeRepo, null, null, null, null, null, null, null, null);
        when(penaltyRepositories.forType(LoanType.GROUP)).thenReturn(groupRepos);

        GroupLoanAccount groupLoan = new GroupLoanAccount();
        groupLoan.setId(20L);
        groupLoan.setStatus(LoanStatus.ACTIVE);
        when(groupAccountRepo.lockById(20L)).thenReturn(Optional.of(groupLoan));

        GroupJournalEntry groupJe = new GroupJournalEntry();
        groupJe.setId(199L);
        when(journalService.post(eq(LoanType.GROUP), any(JournalEntryRequest.class))).thenReturn(groupJe);
        when(groupChargeRepo.saveAndFlush(any(GroupLoanCharge.class))).thenAnswer(inv -> {
            GroupLoanCharge c = inv.getArgument(0);
            if (c.getId() == null) {
                c.setId(c.getChargeType() == ChargeType.PENALTY ? 301L : 402L);
            }
            return c;
        });
        when(groupChargeRepo.findByLoanIdOrderByChargedOnAscIdAsc(20L)).thenReturn(List.of());

        LocalDate chargedOn = LocalDate.of(2026, 2, 10);
        var charge = penaltyService.replayCharge(
            LoanType.GROUP,
            new MigrationPenaltyCommand(20L, new BigDecimal("75.00"), chargedOn, "2026-02-10", "Group late", "GPEN-1")
        );
        assertThat(charge).isInstanceOf(GroupLoanCharge.class);
        assertThat(charge.getId()).isEqualTo(301L);

        when(groupChargeRepo.findByLoanIdOrderByChargedOnAscIdAsc(20L)).thenReturn(List.of((GroupLoanCharge) charge));
        when(penaltyRepositories.paidByCharge(LoanType.GROUP, 20L)).thenReturn(Map.of());

        LocalDate waivedOn = LocalDate.of(2026, 2, 12);
        var waiver = penaltyService.replayWaiver(
            LoanType.GROUP,
            new MigrationWaiverCommand(20L, 301L, new BigDecimal("75.00"), waivedOn, "Group waived", 8L, "GPEN-1")
        );
        assertThat(waiver).isInstanceOf(GroupLoanCharge.class);
        assertThat(waiver.getAmount()).isEqualByComparingTo("-75.00");
        assertThat(waiver.getReversesChargeId()).isEqualTo(301L);
        verify(journalService, times(2)).post(eq(LoanType.GROUP), any(JournalEntryRequest.class));
        verify(accountRepo, never()).lockById(20L);
    }
}
