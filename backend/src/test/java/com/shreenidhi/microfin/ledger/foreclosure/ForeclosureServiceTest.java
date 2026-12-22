package com.shreenidhi.microfin.ledger.foreclosure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.identity.StaffReadService;
import com.shreenidhi.microfin.core.masters.BranchReadService;
import com.shreenidhi.microfin.core.products.ProductCatalog;
import com.shreenidhi.microfin.core.products.ProductCatalog.ProductTerms;
import com.shreenidhi.microfin.core.products.api.InterestMethod;
import com.shreenidhi.microfin.core.products.api.RateBasis;
import com.shreenidhi.microfin.core.products.api.RepaymentFrequency;
import com.shreenidhi.microfin.ledger.LedgerRepositories;
import com.shreenidhi.microfin.ledger.LedgerRepositorySet;
import com.shreenidhi.microfin.ledger.LoanScopeGuard;
import com.shreenidhi.microfin.ledger.domain.ForeclosureStatus;
import com.shreenidhi.microfin.ledger.domain.InstallmentStatus;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.domain.business.BusinessForeclosure;
import com.shreenidhi.microfin.ledger.domain.business.BusinessForeclosureRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccount;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccountRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanChargeRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanInstallment;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanInstallmentRepository;
import com.shreenidhi.microfin.ledger.foreclosure.api.ForeclosureApproveDto;
import com.shreenidhi.microfin.ledger.foreclosure.api.ForeclosureResponse;
import com.shreenidhi.microfin.ledger.journal.JournalService;
import com.shreenidhi.microfin.ledger.posting.BorrowerNamePort;
import com.shreenidhi.microfin.ledger.posting.LoanOwnership;
import com.shreenidhi.microfin.ledger.posting.PostingService;
import com.shreenidhi.microfin.ledger.status.LoanStatusService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

class ForeclosureServiceTest {

    @Test // T-12 U11
    void selfApprovalRequiresBothActionsAtScopeAllAndPrefixesNote() {
        BusinessLoanAccountRepository accountRepo = mock(BusinessLoanAccountRepository.class);
        BusinessLoanInstallmentRepository instRepo = mock(BusinessLoanInstallmentRepository.class);
        BusinessLoanChargeRepository chargeRepo = mock(BusinessLoanChargeRepository.class);
        BusinessForeclosureRepository fclRepo = mock(BusinessForeclosureRepository.class);

        LedgerRepositorySet set = new LedgerRepositorySet(
            accountRepo, instRepo, chargeRepo, null, null, null, null, null, null, null, fclRepo);
        LedgerRepositories ledgerRepositories = mock(LedgerRepositories.class);
        when(ledgerRepositories.forType(LoanType.BUSINESS)).thenReturn(set);

        LoanOwnership ownership = mock(LoanOwnership.class);
        ProductCatalog productCatalog = mock(ProductCatalog.class);
        StaffReadService staffReadService = mock(StaffReadService.class);
        BranchReadService branchReadService = mock(BranchReadService.class);
        BorrowerNamePort borrowerNamePort = mock(BorrowerNamePort.class);
        Clock clock = Clock.fixed(Instant.parse("2026-01-31T05:00:00Z"), AppTime.IST);

        ForeclosureService service = new ForeclosureService(
            ledgerRepositories,
            new LoanScopeGuard(ownership),
            productCatalog,
            mock(PostingService.class),
            mock(JournalService.class),
            mock(LoanStatusService.class),
            staffReadService,
            branchReadService,
            borrowerNamePort,
            mock(ApplicationEventPublisher.class),
            clock
        );

        BusinessLoanAccount loan = new BusinessLoanAccount();
        loan.setId(10L);
        loan.setLoanNumber("BL-10");
        loan.setBorrowerId(99L);
        loan.setBranchId(1L);
        loan.setProductId(1L);
        loan.setDisbursedOn(LocalDate.of(2026, 1, 1));
        loan.setStatus(LoanStatus.ACTIVE);

        BusinessForeclosure fcl = new BusinessForeclosure();
        fcl.setId(77L);
        fcl.setLoanId(10L);
        fcl.setStatus(ForeclosureStatus.REQUESTED);
        fcl.setRequestedBy(5L);
        fcl.setRequestedOn(LocalDate.of(2026, 1, 31));

        BusinessLoanInstallment inst = new BusinessLoanInstallment();
        inst.setId(1L);
        inst.setLoanId(10L);
        inst.setSeqNo(1);
        inst.setDueDate(LocalDate.of(2026, 1, 31));
        inst.setPrincipalDue(new BigDecimal("1000.00"));
        inst.setInterestDue(new BigDecimal("200.00"));
        inst.setAmountDue(new BigDecimal("1200.00"));
        inst.setPaidAmount(BigDecimal.ZERO);
        inst.setStatus(InstallmentStatus.PENDING);

        when(fclRepo.findLoanIdById(77L)).thenReturn(Optional.of(10L));
        when(accountRepo.lockById(10L)).thenReturn(Optional.of(loan));
        when(fclRepo.lockById(77L)).thenReturn(Optional.of(fcl));
        when(instRepo.findByLoanIdAndStatusNotOrderBySeqNo(10L, InstallmentStatus.PAID)).thenReturn(List.of(inst));
        when(instRepo.findByLoanIdOrderBySeqNo(10L)).thenReturn(List.of(inst));
        when(chargeRepo.findByLoanIdAndAmountGreaterThanOrderByChargedOnAscIdAsc(any(), any())).thenReturn(List.of());
        when(productCatalog.termsOf(1L)).thenReturn(new ProductTerms(
            1L, LoanType.BUSINESS, "BL", "Business Loan", new BigDecimal("1.5"), RateBasis.MONTHLY,
            InterestMethod.FLAT, Set.of(RepaymentFrequency.MONTHLY), new BigDecimal("1000"),
            new BigDecimal("300000"), new BigDecimal("3"), null, 0, 1, 90, 0, 1, false, false, true, true));
        when(fclRepo.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));
        when(staffReadService.displayNames(any())).thenReturn(Map.of(5L, "Maker Admin"));
        when(borrowerNamePort.nameOf(LoanType.BUSINESS, 99L)).thenReturn(Optional.of("Borrower"));
        when(branchReadService.nameOf(1L)).thenReturn(Optional.of("Main"));

        CurrentUser branchBoth = new CurrentUser(5L, "bm", "BM", LoanType.BUSINESS, Set.of(1L), Map.of(
            ForeclosurePermissions.FORECLOSURE_REQUEST, DataScope.BRANCH,
            ForeclosurePermissions.FORECLOSURE_APPROVE, DataScope.BRANCH
        ));
        assertThatThrownBy(() -> service.approve(
            77L, new ForeclosureApproveDto(new BigDecimal("1200.00"), null, null, "ok"), branchBoth))
            .isInstanceOf(ForeclosureException.class)
            .extracting(e -> ((ForeclosureException) e).getCode())
            .isEqualTo(ForeclosureException.FORECLOSURE_SELF_APPROVAL);

        CurrentUser allBoth = new CurrentUser(5L, "admin", "Admin", LoanType.BUSINESS, Set.of(1L), Map.of(
            ForeclosurePermissions.FORECLOSURE_REQUEST, DataScope.ALL,
            ForeclosurePermissions.FORECLOSURE_APPROVE, DataScope.ALL
        ));
        ForeclosureResponse resp = service.approve(
            77L, new ForeclosureApproveDto(new BigDecimal("1200.00"), null, null, "verified"), allBoth);
        assertThat(resp.status()).isEqualTo(ForeclosureStatus.APPROVED);
        assertThat(resp.decisionNote()).isEqualTo("SELF-APPROVED: verified");
    }
}
