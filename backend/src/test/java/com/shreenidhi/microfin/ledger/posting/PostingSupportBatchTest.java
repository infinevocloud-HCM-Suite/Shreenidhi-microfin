package com.shreenidhi.microfin.ledger.posting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.shreenidhi.microfin.ledger.LedgerRepositorySet;
import com.shreenidhi.microfin.ledger.domain.AllocationKind;
import com.shreenidhi.microfin.ledger.domain.ChargeType;
import com.shreenidhi.microfin.ledger.domain.PaymentMode;
import com.shreenidhi.microfin.ledger.domain.ReceiptStatus;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAllocation;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAllocationRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanCharge;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanChargeRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanInstallment;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanReceipt;
import com.shreenidhi.microfin.ledger.posting.api.ReceiptResponse;
import com.shreenidhi.microfin.ledger.posting.api.ReceiptSummary;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Unit tests (U7) for {@link PostingSupport} batch charge and receipt summary helpers. */
class PostingSupportBatchTest {

    @Test // U7
    void loadOpenChargesByLoanMatchesSingleLoanLoadAndRunsThreeQueries() {
        BusinessLoanChargeRepository chargeRepo = mock(BusinessLoanChargeRepository.class);
        BusinessLoanAllocationRepository allocRepo = mock(BusinessLoanAllocationRepository.class);
        LedgerRepositorySet repos = new LedgerRepositorySet(
            null, null, chargeRepo, null, allocRepo, null, null, null, null, null, null);

        assertThat(PostingSupport.loadOpenChargesByLoan(repos, List.of())).isEmpty();
        assertThat(PostingSupport.loadOpenChargesByLoan(repos, null)).isEmpty();
        verifyNoInteractions(chargeRepo, allocRepo);

        // Loan 1: c1 reversed, c2 paid in full (100), c3 part-paid (200 - 50 = 150)
        // Loan 2: c4 unpaid (300)
        // Loan 3: no charges
        BusinessLoanCharge c1 = charge(101L, 1L, ChargeType.PENALTY, "100.00", LocalDate.of(2026, 12, 1));
        BusinessLoanCharge c2 = charge(102L, 1L, ChargeType.PENALTY, "100.00", LocalDate.of(2026, 12, 2));
        BusinessLoanCharge c3 = charge(103L, 1L, ChargeType.BOUNCE, "200.00", LocalDate.of(2026, 12, 3));
        BusinessLoanCharge c4 = charge(104L, 2L, ChargeType.PENALTY, "300.00", LocalDate.of(2026, 12, 4));

        BusinessLoanAllocation a2 = chargeAlloc(102L, "100.00");
        BusinessLoanAllocation a3 = chargeAlloc(103L, "50.00");

        when(chargeRepo.findByLoanIdInAndAmountGreaterThanOrderByLoanIdAscChargedOnAscIdAsc(
            anyCollection(), org.mockito.ArgumentMatchers.eq(BigDecimal.ZERO)))
            .thenReturn(List.of(c1, c2, c3, c4));
        when(chargeRepo.findReversedChargeIdsByLoanIdIn(anyCollection())).thenReturn(List.of(101L));
        when(allocRepo.findByChargeIdIn(List.of(102L, 103L, 104L))).thenReturn(List.of(a2, a3));

        // Match single-loan stubs too
        when(chargeRepo.findByLoanIdAndAmountGreaterThanOrderByChargedOnAscIdAsc(1L, BigDecimal.ZERO))
            .thenReturn(List.of(c1, c2, c3));
        when(chargeRepo.findReversedChargeIds(1L)).thenReturn(List.of(101L));
        when(allocRepo.findByChargeIdIn(List.of(102L, 103L))).thenReturn(List.of(a2, a3));

        when(chargeRepo.findByLoanIdAndAmountGreaterThanOrderByChargedOnAscIdAsc(2L, BigDecimal.ZERO))
            .thenReturn(List.of(c4));
        when(chargeRepo.findReversedChargeIds(2L)).thenReturn(List.of());
        when(allocRepo.findByChargeIdIn(List.of(104L))).thenReturn(List.of());

        when(chargeRepo.findByLoanIdAndAmountGreaterThanOrderByChargedOnAscIdAsc(3L, BigDecimal.ZERO))
            .thenReturn(List.of());

        Map<Long, List<ChargeBalance>> batch = PostingSupport.loadOpenChargesByLoan(repos, List.of(1L, 2L, 3L));
        verify(chargeRepo, times(1)).findByLoanIdInAndAmountGreaterThanOrderByLoanIdAscChargedOnAscIdAsc(
            anyCollection(), org.mockito.ArgumentMatchers.eq(BigDecimal.ZERO));
        verify(chargeRepo, times(1)).findReversedChargeIdsByLoanIdIn(anyCollection());
        verify(allocRepo, times(1)).findByChargeIdIn(List.of(102L, 103L, 104L));

        assertThat(batch).containsKeys(1L, 2L, 3L);
        assertThat(batch.get(1L)).isEqualTo(PostingSupport.loadOpenCharges(repos, 1L));
        assertThat(batch.get(2L)).isEqualTo(PostingSupport.loadOpenCharges(repos, 2L));
        assertThat(batch.get(3L)).isEqualTo(PostingSupport.loadOpenCharges(repos, 3L));
        assertThat(batch.get(3L)).isEmpty();
    }

    @Test // U7
    void buildReceiptSummaryAndToAllocationItemsPreserveExactMapping() {
        BusinessLoanReceipt receipt = new BusinessLoanReceipt();
        receipt.setId(55L);
        receipt.setReceiptNumber("RCP-0055");
        receipt.setReceiptDate(LocalDate.of(2026, 12, 20));
        receipt.setRecordedAt(LocalDateTime.of(2026, 12, 20, 11, 15));
        receipt.setAmount(new BigDecimal("1250.00"));
        receipt.setMode(PaymentMode.UPI);
        receipt.setReference("UTR-99");
        receipt.setEmiOnly(false);
        receipt.setStatus(ReceiptStatus.POSTED);
        receipt.setCollectedBy(10L);
        receipt.setRecordedBy(11L);

        BusinessLoanInstallment inst = new BusinessLoanInstallment();
        inst.setId(201L);
        inst.setSeqNo(2);
        inst.setDueDate(LocalDate.of(2026, 12, 15));

        BusinessLoanCharge ch = charge(301L, 1L, ChargeType.BOUNCE, "250.00", LocalDate.of(2026, 12, 16));

        BusinessLoanAllocation a1 = new BusinessLoanAllocation();
        a1.setInstallmentId(201L);
        a1.setKind(AllocationKind.PRINCIPAL);
        a1.setAmount(new BigDecimal("900.00"));

        BusinessLoanAllocation a2 = new BusinessLoanAllocation();
        a2.setInstallmentId(201L);
        a2.setKind(AllocationKind.INTEREST);
        a2.setAmount(new BigDecimal("100.00"));

        BusinessLoanAllocation a3 = new BusinessLoanAllocation();
        a3.setChargeId(301L);
        a3.setKind(AllocationKind.PENALTY);
        a3.setAmount(new BigDecimal("250.00"));

        ReceiptSummary summary = PostingSupport.buildReceiptSummary(
            receipt,
            List.of(a1, a2, a3),
            true,
            Map.of(10L, "Collector", 11L, "Recorder"),
            Map.of("UPI", "UPI Transfer"));

        assertThat(summary.status()).isEqualTo(ReceiptStatus.REVERSED);
        assertThat(summary.modeLabel()).isEqualTo("UPI Transfer");
        assertThat(summary.collectedByName()).isEqualTo("Collector");
        assertThat(summary.recordedByName()).isEqualTo("Recorder");
        assertThat(summary.principalApplied()).isEqualByComparingTo("900.00");
        assertThat(summary.interestApplied()).isEqualByComparingTo("100.00");
        assertThat(summary.penaltyApplied()).isEqualByComparingTo("250.00");
        assertThat(summary.feeApplied()).isEqualByComparingTo("0.00");

        List<ReceiptResponse.AllocationItem> items = PostingSupport.toAllocationItems(
            List.of(a1, a3), Map.of(201L, inst), Map.of(301L, ch));
        assertThat(items).containsExactly(
            new ReceiptResponse.AllocationItem(
                AllocationKind.PRINCIPAL, 2, LocalDate.of(2026, 12, 15), null, new BigDecimal("900.00")),
            new ReceiptResponse.AllocationItem(
                AllocationKind.PENALTY, null, null, ChargeType.BOUNCE, new BigDecimal("250.00")));
    }

    private static BusinessLoanCharge charge(Long id, Long loanId, ChargeType type, String amount, LocalDate on) {
        BusinessLoanCharge c = new BusinessLoanCharge();
        c.setId(id);
        c.setLoanId(loanId);
        c.setChargeType(type);
        c.setAmount(new BigDecimal(amount));
        c.setChargedOn(on);
        return c;
    }

    private static BusinessLoanAllocation chargeAlloc(Long chargeId, String amount) {
        BusinessLoanAllocation a = new BusinessLoanAllocation();
        a.setChargeId(chargeId);
        a.setKind(AllocationKind.PENALTY);
        a.setAmount(new BigDecimal(amount));
        return a;
    }
}

