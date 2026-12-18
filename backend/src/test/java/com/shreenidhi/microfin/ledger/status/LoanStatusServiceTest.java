package com.shreenidhi.microfin.ledger.status;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.core.products.ProductCatalog;
import com.shreenidhi.microfin.core.products.ProductCatalog.ProductTerms;
import com.shreenidhi.microfin.ledger.LedgerRepositories;
import com.shreenidhi.microfin.ledger.LedgerRepositorySet;
import com.shreenidhi.microfin.ledger.domain.InstallmentStatus;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccount;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccountRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanChargeRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanInstallment;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanInstallmentRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanStatusHistory;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanStatusHistoryRepository;
import org.mockito.ArgumentCaptor;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

class LoanStatusServiceTest {

    @Test // U8
    void reasonStringsMatchSpecAndNeverExceed500Chars() {
        String jobOverdue = LoanStatusService.jobReason(LoanStatus.OVERDUE, 12, new StatusTerms(1, 90));
        assertThat(jobOverdue).isEqualTo("DPD 12 (overdue after 1, NPA after 90)");
        assertThat(jobOverdue.length()).isLessThanOrEqualTo(500);

        String jobClosed = LoanStatusService.jobReason(LoanStatus.CLOSED, 0, new StatusTerms(1, 90));
        assertThat(jobClosed).isEqualTo("Fully paid (status job)");

        String receiptClose = LoanStatusService.receiptCloseReason("RCP-2026-000123");
        assertThat(receiptClose).isEqualTo("Fully paid by receipt RCP-2026-000123");

        String waiverClose = LoanStatusService.waiverCloseReason();
        assertThat(waiverClose).isEqualTo("Fully paid after penalty waiver");

        String longReason = LoanStatusService.truncateReason("x".repeat(600));
        assertThat(longReason).hasSize(500);
    }

    @Test // T-38 U9
    void applyAfterReversal() {
        BusinessLoanAccountRepository accountRepo = mock(BusinessLoanAccountRepository.class);
        BusinessLoanInstallmentRepository instRepo = mock(BusinessLoanInstallmentRepository.class);
        BusinessLoanChargeRepository chargeRepo = mock(BusinessLoanChargeRepository.class);
        BusinessLoanStatusHistoryRepository historyRepo = mock(BusinessLoanStatusHistoryRepository.class);
        LedgerRepositorySet set = new LedgerRepositorySet(
            accountRepo, instRepo, chargeRepo, null, null, null, historyRepo, null, null, null);
        LedgerRepositories repos = mock(LedgerRepositories.class);
        when(repos.forType(LoanType.BUSINESS)).thenReturn(set);

        ProductCatalog catalog = mock(ProductCatalog.class);
        ProductTerms terms = mock(ProductTerms.class);
        when(terms.overdueAfterDays()).thenReturn(1);
        when(terms.npaAfterDays()).thenReturn(90);
        when(catalog.termsOf(1L)).thenReturn(terms);
        Clock clock = Clock.fixed(Instant.parse("2026-02-22T05:00:00Z"), ZoneId.of("Asia/Kolkata"));
        LoanStatusService svc = new LoanStatusService(
            repos, catalog, mock(ApplicationEventPublisher.class), clock);

        when(chargeRepo.findByLoanIdAndAmountGreaterThanOrderByChargedOnAscIdAsc(1L, BigDecimal.ZERO))
            .thenReturn(List.of());

        BusinessLoanInstallment futureInst = new BusinessLoanInstallment();
        futureInst.setId(1L);
        futureInst.setSeqNo(1);
        futureInst.setDueDate(LocalDate.of(2026, 3, 1));
        futureInst.setPrincipalDue(new BigDecimal("100.00"));
        futureInst.setInterestDue(new BigDecimal("10.00"));
        futureInst.setAmountDue(new BigDecimal("110.00"));
        futureInst.setPaidAmount(BigDecimal.ZERO);
        futureInst.setStatus(InstallmentStatus.PENDING);

        BusinessLoanAccount closedLoan = new BusinessLoanAccount();
        closedLoan.setId(1L);
        closedLoan.setProductId(1L);
        closedLoan.setStatus(LoanStatus.CLOSED);
        closedLoan.setClosedOn(LocalDate.of(2026, 2, 20));
        when(accountRepo.findById(1L)).thenReturn(Optional.of(closedLoan));
        when(instRepo.findByLoanIdAndStatusNotOrderBySeqNo(1L, InstallmentStatus.PAID))
            .thenReturn(List.of(futureInst));

        svc.applyAfterReversal(LoanType.BUSINESS, 1L, 12L, "Reopened: receipt R1 reversed by R2", "Receipt R1 reversed");
        assertThat(closedLoan.getStatus()).isEqualTo(LoanStatus.ACTIVE);
        assertThat(closedLoan.getClosedOn()).isNull();
        ArgumentCaptor<BusinessLoanStatusHistory> historyCaptor = ArgumentCaptor.forClass(BusinessLoanStatusHistory.class);
        verify(historyRepo).save(historyCaptor.capture());
        assertThat(historyCaptor.getValue().getReason()).isEqualTo("Reopened: receipt R1 reversed by R2");
        assertThat(historyCaptor.getValue().getFromStatus()).isEqualTo(LoanStatus.CLOSED);
        assertThat(historyCaptor.getValue().getToStatus()).isEqualTo(LoanStatus.ACTIVE);

        BusinessLoanInstallment overdueInst = new BusinessLoanInstallment();
        overdueInst.setId(2L);
        overdueInst.setSeqNo(1);
        overdueInst.setDueDate(LocalDate.of(2026, 2, 15));
        overdueInst.setPrincipalDue(new BigDecimal("100.00"));
        overdueInst.setInterestDue(new BigDecimal("10.00"));
        overdueInst.setAmountDue(new BigDecimal("110.00"));
        overdueInst.setPaidAmount(BigDecimal.ZERO);
        overdueInst.setStatus(InstallmentStatus.OVERDUE);

        closedLoan.setStatus(LoanStatus.ACTIVE);
        when(instRepo.findByLoanIdAndStatusNotOrderBySeqNo(1L, InstallmentStatus.PAID))
            .thenReturn(List.of(overdueInst));
        svc.applyAfterReversal(LoanType.BUSINESS, 1L, 12L, "Reopened", "Receipt R1 reversed");
        assertThat(closedLoan.getStatus()).isEqualTo(LoanStatus.OVERDUE);

        closedLoan.setStatus(LoanStatus.NPA);
        svc.applyAfterReversal(LoanType.BUSINESS, 1L, 12L, "Reopened", "Receipt R1 reversed");
        assertThat(closedLoan.getStatus()).isEqualTo(LoanStatus.NPA);

        closedLoan.setStatus(LoanStatus.ACTIVE);
        when(instRepo.findByLoanIdAndStatusNotOrderBySeqNo(1L, InstallmentStatus.PAID))
            .thenReturn(List.of(futureInst));
        org.mockito.Mockito.clearInvocations(historyRepo);
        svc.applyAfterReversal(LoanType.BUSINESS, 1L, 12L, "Reopened", "Receipt R1 reversed");
        verify(historyRepo, never()).save(any());
    }
}
