package com.shreenidhi.microfin.ledger.collection;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.core.identity.StaffReadService;
import com.shreenidhi.microfin.core.masters.BranchReadService;
import com.shreenidhi.microfin.core.settings.LookupService;
import com.shreenidhi.microfin.ledger.LedgerRepositories;
import com.shreenidhi.microfin.ledger.LedgerRepositorySet;
import com.shreenidhi.microfin.ledger.LoanScopeGuard;
import com.shreenidhi.microfin.ledger.collection.api.DueLoanRow;
import com.shreenidhi.microfin.ledger.collection.api.DueLoanStatus;
import com.shreenidhi.microfin.ledger.domain.LoanAllocationRepository;
import com.shreenidhi.microfin.ledger.domain.LoanChargeRepository;
import com.shreenidhi.microfin.ledger.domain.LoanInstallmentRepository;
import com.shreenidhi.microfin.ledger.domain.LoanInstallmentRepository.LoanInstallmentAggregate;
import com.shreenidhi.microfin.ledger.domain.LoanReceiptRepository;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccount;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccountRepository;
import com.shreenidhi.microfin.ledger.handover.CashInHand;
import com.shreenidhi.microfin.ledger.posting.BorrowerNamePort;
import com.shreenidhi.microfin.ledger.posting.CollectionPermissions;
import com.shreenidhi.microfin.ledger.posting.LoanOwnership;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.jpa.domain.Specification;

/** Unit tests (U1) for {@link DueLoanStatus} derivation, {@code pastTenure}, and {@code FORECLOSED} zeroing. */
class CollectionDueStatusTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 22);
    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-12-22T06:00:00Z"), ZoneOffset.UTC);

    @Test
    void derivesEveryStatusInStrictPriorityOrder() {
        assertThat(CollectionQueryService.deriveCollectionStatus(
            new BigDecimal("500.00"), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, true))
            .isEqualTo(DueLoanStatus.PAID_TODAY);

        assertThat(CollectionQueryService.deriveCollectionStatus(
            new BigDecimal("500.00"), new BigDecimal("100.00"), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, false))
            .isEqualTo(DueLoanStatus.PARTIAL);

        assertThat(CollectionQueryService.deriveCollectionStatus(
            BigDecimal.ZERO, new BigDecimal("100.00"), new BigDecimal("100.00"), BigDecimal.ZERO, BigDecimal.ZERO, false))
            .isEqualTo(DueLoanStatus.OVERDUE);

        assertThat(CollectionQueryService.deriveCollectionStatus(
            BigDecimal.ZERO, new BigDecimal("50.00"), BigDecimal.ZERO, new BigDecimal("50.00"), BigDecimal.ZERO, false))
            .isEqualTo(DueLoanStatus.OVERDUE);

        assertThat(CollectionQueryService.deriveCollectionStatus(
            BigDecimal.ZERO, new BigDecimal("250.00"), BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("250.00"), false))
            .isEqualTo(DueLoanStatus.OVERDUE);

        // Fee-only (feeDue > 0, nothing else) -> DUE, never OVERDUE
        assertThat(CollectionQueryService.deriveCollectionStatus(
            BigDecimal.ZERO, new BigDecimal("150.00"), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, false))
            .isEqualTo(DueLoanStatus.DUE);

        assertThat(CollectionQueryService.deriveCollectionStatus(
            BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, true))
            .isEqualTo(DueLoanStatus.ADVANCE);

        assertThat(CollectionQueryService.deriveCollectionStatus(
            BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, false))
            .isEqualTo(DueLoanStatus.NOT_DUE);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    @Test
    void zerosForeclosedBalancesAndComputesPastTenure() {
        BusinessLoanAccountRepository accountRepo = mock(BusinessLoanAccountRepository.class);
        LoanInstallmentRepository instRepo = mock(LoanInstallmentRepository.class);
        LoanChargeRepository chargeRepo = mock(LoanChargeRepository.class);
        LoanReceiptRepository receiptRepo = mock(LoanReceiptRepository.class);
        LoanAllocationRepository allocRepo = mock(LoanAllocationRepository.class);

        LedgerRepositorySet set = new LedgerRepositorySet(
            accountRepo, instRepo, chargeRepo, receiptRepo, allocRepo,
            null, null, null, null, null, null);
        LedgerRepositories ledgerRepos = mock(LedgerRepositories.class);
        when(ledgerRepos.forType(LoanType.BUSINESS)).thenReturn(set);

        LoanOwnership ownership = mock(LoanOwnership.class);
        when(ownership.holdersOf(eq(LoanType.BUSINESS), any(), eq(TODAY))).thenReturn(Map.of());
        BorrowerNamePort borrowerPort = mock(BorrowerNamePort.class);
        when(borrowerPort.detailsOf(eq(LoanType.BUSINESS), any())).thenReturn(Map.of());
        BranchReadService branchService = mock(BranchReadService.class);
        when(branchService.namesOf(any())).thenReturn(Map.of(10L, "Main Branch"));

        CollectionQueryService service = new CollectionQueryService(
            ledgerRepos,
            new LoanScopeGuard(ownership),
            ownership,
            borrowerPort,
            branchService,
            mock(StaffReadService.class),
            mock(CashInHand.class),
            mock(LookupService.class),
            FIXED_CLOCK);

        BusinessLoanAccount foreclosed = new BusinessLoanAccount();
        foreclosed.setId(1L);
        foreclosed.setLoanNumber("BL-001");
        foreclosed.setBorrowerId(11L);
        foreclosed.setBranchId(10L);
        foreclosed.setInstalmentAmount(new BigDecimal("500.00"));
        foreclosed.setStatus(LoanStatus.FORECLOSED);
        foreclosed.setEndDate(TODAY.plusDays(10));

        BusinessLoanAccount pastTenureLoan = new BusinessLoanAccount();
        pastTenureLoan.setId(2L);
        pastTenureLoan.setLoanNumber("BL-002");
        pastTenureLoan.setBorrowerId(12L);
        pastTenureLoan.setBranchId(10L);
        pastTenureLoan.setInstalmentAmount(new BigDecimal("500.00"));
        pastTenureLoan.setStatus(LoanStatus.ACTIVE);
        pastTenureLoan.setEndDate(TODAY.minusDays(1));

        when(accountRepo.findAll(any(Specification.class))).thenReturn(List.of(foreclosed, pastTenureLoan));

        LoanInstallmentAggregate fclAgg = mock(LoanInstallmentAggregate.class);
        when(fclAgg.getLoanId()).thenReturn(1L);
        when(fclAgg.getTodayEmiDue()).thenReturn(new BigDecimal("500.00"));
        when(fclAgg.getOverdueEarlierDue()).thenReturn(new BigDecimal("400.00"));
        when(fclAgg.getInstalmentOutstanding()).thenReturn(new BigDecimal("900.00"));
        when(fclAgg.getNextDueDate()).thenReturn(TODAY);
        when(fclAgg.getOverdueInstalments()).thenReturn(1L);
        when(fclAgg.getHasFuturePaidFlag()).thenReturn(0);

        LoanInstallmentAggregate activeAgg = mock(LoanInstallmentAggregate.class);
        when(activeAgg.getLoanId()).thenReturn(2L);
        when(activeAgg.getTodayEmiDue()).thenReturn(new BigDecimal("500.00"));
        when(activeAgg.getOverdueEarlierDue()).thenReturn(BigDecimal.ZERO);
        when(activeAgg.getInstalmentOutstanding()).thenReturn(new BigDecimal("500.00"));
        when(activeAgg.getNextDueDate()).thenReturn(TODAY);
        when(activeAgg.getOverdueInstalments()).thenReturn(0L);
        when(activeAgg.getHasFuturePaidFlag()).thenReturn(0);

        when(instRepo.aggregateDuesByLoanIdIn(any(), eq(TODAY))).thenReturn(List.of(fclAgg, activeAgg));
        when(chargeRepo.findByLoanIdInAndAmountGreaterThanOrderByLoanIdAscChargedOnAscIdAsc(any(), any()))
            .thenReturn(List.of());
        when(receiptRepo.findByLoanIdInAndStatusAndReceiptDate(any(), any(), eq(TODAY))).thenReturn(List.of());

        CurrentUser user = new CurrentUser(
            5L, "admin", "Admin", LoanType.BUSINESS, Set.of(10L),
            Map.of(CollectionPermissions.COLLECTION_VIEW, DataScope.ALL));

        Page<DueLoanRow> page = service.dues(user, null, null, List.of("ALL"), null, 0, 20, null);
        assertThat(page.getContent()).hasSize(2);

        DueLoanRow activeRow = page.getContent().get(0);
        assertThat(activeRow.loanNumber()).isEqualTo("BL-002");
        assertThat(activeRow.pastTenure()).isTrue();

        DueLoanRow foreclosedRow = page.getContent().get(1);
        assertThat(foreclosedRow.loanNumber()).isEqualTo("BL-001");
        assertThat(foreclosedRow.todayEmiDue()).isEqualByComparingTo("0.00");
        assertThat(foreclosedRow.overdueEarlierDue()).isEqualByComparingTo("0.00");
        assertThat(foreclosedRow.instalmentDue()).isEqualByComparingTo("0.00");
        assertThat(foreclosedRow.instalmentOutstanding()).isEqualByComparingTo("0.00");
        assertThat(foreclosedRow.chargesDue()).isEqualByComparingTo("0.00");
        assertThat(foreclosedRow.totalDue()).isEqualByComparingTo("0.00");
        assertThat(foreclosedRow.maxCollectible()).isEqualByComparingTo("0.00");
        assertThat(foreclosedRow.overdueInstalments()).isZero();
        assertThat(foreclosedRow.nextDueDate()).isNull();
        assertThat(foreclosedRow.pastTenure()).isFalse();
    }
}

