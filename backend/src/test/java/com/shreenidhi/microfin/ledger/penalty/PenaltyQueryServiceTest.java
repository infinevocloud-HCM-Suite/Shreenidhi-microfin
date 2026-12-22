package com.shreenidhi.microfin.ledger.penalty;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.core.identity.StaffReadService;
import com.shreenidhi.microfin.core.products.ProductCatalog;
import com.shreenidhi.microfin.core.products.ProductCatalog.PenaltyRuleView;
import com.shreenidhi.microfin.core.products.ProductCatalog.ProductTerms;
import com.shreenidhi.microfin.core.products.api.InterestMethod;
import com.shreenidhi.microfin.core.products.api.PenaltyRuleType;
import com.shreenidhi.microfin.core.products.api.RateBasis;
import com.shreenidhi.microfin.ledger.LedgerRepositorySet;
import com.shreenidhi.microfin.ledger.LoanScopeGuard;
import com.shreenidhi.microfin.ledger.domain.ChargeType;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccount;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccountRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanCharge;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanChargeRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanInstallmentRepository;
import com.shreenidhi.microfin.ledger.penalty.api.PenaltyFilter;
import com.shreenidhi.microfin.ledger.penalty.api.PenaltyListResponse;
import com.shreenidhi.microfin.ledger.penalty.api.PenaltyRow;
import com.shreenidhi.microfin.ledger.posting.BorrowerNamePort;
import com.shreenidhi.microfin.ledger.posting.LoanOwnership;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class PenaltyQueryServiceTest {

    private PenaltyRepositories penaltyRepositories;
    private ProductCatalog productCatalog;
    private StaffReadService staffReadService;
    private BusinessLoanAccountRepository accountRepo;
    private BusinessLoanInstallmentRepository instRepo;
    private BusinessLoanChargeRepository chargeRepo;
    private PenaltyQueryService queryService;
    private CurrentUser user;

    @BeforeEach
    void setUp() {
        penaltyRepositories = mock(PenaltyRepositories.class);
        productCatalog = mock(ProductCatalog.class);
        staffReadService = mock(StaffReadService.class);
        accountRepo = mock(BusinessLoanAccountRepository.class);
        instRepo = mock(BusinessLoanInstallmentRepository.class);
        chargeRepo = mock(BusinessLoanChargeRepository.class);

        LedgerRepositorySet repos = new LedgerRepositorySet(
            accountRepo, instRepo, chargeRepo, null, null, null, null, null, null, null);
        when(penaltyRepositories.forType(LoanType.BUSINESS)).thenReturn(repos);

        Clock clock = Clock.fixed(Instant.parse("2026-03-01T05:00:00Z"), ZoneId.of("Asia/Kolkata"));
        queryService = new PenaltyQueryService(
            penaltyRepositories,
            productCatalog,
            staffReadService,
            mock(BorrowerNamePort.class),
            new LoanScopeGuard(mock(LoanOwnership.class)),
            clock
        );
        user = new CurrentUser(
            5L, "mgr", "Manager", LoanType.BUSINESS,
            Set.of(1L),
            Map.of(PenaltyPermissions.PENALTY_VIEW, DataScope.ALL)
        );
    }

    @Test // U13
    void statusAndOrder() {
        BusinessLoanAccount loan = new BusinessLoanAccount();
        loan.setId(1L);
        loan.setLoanNumber("BL-1");
        loan.setBorrowerId(99L);
        loan.setProductId(1L);
        loan.setStatus(LoanStatus.ACTIVE);
        when(accountRepo.findById(1L)).thenReturn(Optional.of(loan));
        when(instRepo.findByLoanIdOrderBySeqNo(1L)).thenReturn(List.of());
        when(productCatalog.termsOf(1L)).thenReturn(new ProductTerms(
            1L, LoanType.BUSINESS, "BL", "Business Loan", BigDecimal.ONE, RateBasis.MONTHLY,
            InterestMethod.FLAT, Set.of(), BigDecimal.TEN, BigDecimal.TEN,
            BigDecimal.ZERO, BigDecimal.ZERO, 0, 1, 90, 0, 1, false, false, false, true));
        when(productCatalog.penaltyRuleOf(1L)).thenReturn(new PenaltyRuleView(
            PenaltyRuleType.MONTHLY_FLAT, new BigDecimal("500.00"), 0, null, null, false, List.of()));

        BusinessLoanCharge paid = penalty(1L, "2026-01", "500.00", LocalDate.of(2026, 1, 31));
        BusinessLoanCharge waived = penalty(2L, "2026-02", "500.00", LocalDate.of(2026, 2, 28));
        BusinessLoanCharge waiver = new BusinessLoanCharge();
        waiver.setId(3L);
        waiver.setLoanId(1L);
        waiver.setChargeType(ChargeType.WAIVER);
        waiver.setReversesChargeId(2L);
        waiver.setAmount(new BigDecimal("-500.00"));
        waiver.setChargedOn(LocalDate.of(2026, 3, 1));
        BusinessLoanCharge partly = penalty(4L, "2026-03", "500.00", LocalDate.of(2026, 3, 31));
        BusinessLoanCharge unpaid = penalty(5L, "2026-04", "500.00", LocalDate.of(2026, 4, 30));

        when(chargeRepo.findByLoanIdOrderByChargedOnAscIdAsc(1L))
            .thenReturn(List.of(paid, waived, waiver, partly, unpaid));
        when(penaltyRepositories.paidByCharge(LoanType.BUSINESS, 1L))
            .thenReturn(Map.of(1L, new BigDecimal("500.00"), 4L, new BigDecimal("200.00")));

        PenaltyListResponse resp = queryService.list(LoanType.BUSINESS, 1L, PenaltyFilter.ALL, user);
        assertThat(resp.counts()).containsEntry(PenaltyFilter.ALL, 4L)
            .containsEntry(PenaltyFilter.PAID, 1L)
            .containsEntry(PenaltyFilter.WAIVED, 1L)
            .containsEntry(PenaltyFilter.PARTLY_PAID, 1L)
            .containsEntry(PenaltyFilter.UNPAID, 1L);
        assertThat(resp.unpaidTotal()).isEqualByComparingTo("800.00");
        // Open rows first (partly, unpaid), then closed rows (paid, waived)
        assertThat(resp.items()).extracting(PenaltyRow::status)
            .containsExactly(PenaltyFilter.PARTLY_PAID, PenaltyFilter.UNPAID, PenaltyFilter.PAID, PenaltyFilter.WAIVED);
    }

    @Test // U14
    void waiveLimitOf() {
        when(staffReadService.penaltyWaiveLimitsFor(5L, LoanType.BUSINESS, PenaltyPermissions.PENALTY_WAIVE))
            .thenReturn(Arrays.asList(new BigDecimal("300.00"), null));
        assertThat(queryService.waiveLimitOf(LoanType.BUSINESS, user)).isNull();

        when(staffReadService.penaltyWaiveLimitsFor(5L, LoanType.BUSINESS, PenaltyPermissions.PENALTY_WAIVE))
            .thenReturn(List.of(new BigDecimal("300.00"), new BigDecimal("1000.00")));
        assertThat(queryService.waiveLimitOf(LoanType.BUSINESS, user)).isEqualByComparingTo("1000.00");

        when(staffReadService.penaltyWaiveLimitsFor(5L, LoanType.BUSINESS, PenaltyPermissions.PENALTY_WAIVE))
            .thenReturn(List.of());
        assertThat(queryService.waiveLimitOf(LoanType.BUSINESS, user)).isEqualByComparingTo("0.00");
    }

    private static BusinessLoanCharge penalty(Long id, String period, String amount, LocalDate chargedOn) {
        BusinessLoanCharge c = new BusinessLoanCharge();
        c.setId(id);
        c.setLoanId(1L);
        c.setChargeType(ChargeType.PENALTY);
        c.setPeriodKey(period);
        c.setAmount(new BigDecimal(amount));
        c.setChargedOn(chargedOn);
        return c;
    }
}
