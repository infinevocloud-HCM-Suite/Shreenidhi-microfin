package com.shreenidhi.microfin.ledger.reversal;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.shreenidhi.microfin.common.error.ConflictException;
import com.shreenidhi.microfin.core.settings.AppSettings;
import com.shreenidhi.microfin.ledger.LedgerRepositorySet;
import com.shreenidhi.microfin.ledger.domain.LoanAllocationRepository;
import com.shreenidhi.microfin.ledger.domain.LoanChargeRepository;
import com.shreenidhi.microfin.ledger.domain.LoanReceiptRepository;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.domain.PaymentMode;
import com.shreenidhi.microfin.ledger.domain.ReversalKind;
import com.shreenidhi.microfin.ledger.domain.ReversalRequestRepository;
import com.shreenidhi.microfin.ledger.domain.ReversalStatus;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccount;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAllocation;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanReceipt;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ReversalGuardsTest {

    private AppSettings appSettings;
    private ReversalSettings settings;
    private LoanReceiptRepository receiptRepo;
    private LoanAllocationRepository allocationRepo;
    private LoanChargeRepository chargeRepo;
    private ReversalRequestRepository requestRepo;
    private LedgerRepositorySet repos;

    @BeforeEach
    void setUp() {
        appSettings = mock(AppSettings.class);
        settings = new ReversalSettings(appSettings);
        receiptRepo = mock(LoanReceiptRepository.class);
        allocationRepo = mock(LoanAllocationRepository.class);
        chargeRepo = mock(LoanChargeRepository.class);
        requestRepo = mock(ReversalRequestRepository.class);
        repos = new LedgerRepositorySet(
            null, null, chargeRepo, receiptRepo, allocationRepo, null, null, null, null, requestRepo);
    }

    @Test // U1
    void window() {
        LocalDate today = LocalDate.of(2026, 2, 22);
        BusinessLoanAccount loan = activeLoan(10L);
        BusinessLoanReceipt cash400 = receipt(1L, loan.getId(), PaymentMode.CASH, today.minusDays(400), null);

        when(appSettings.getLong(ReversalSettings.REVERSAL_WINDOW_DAYS)).thenReturn(0L);
        assertThatCode(() ->
            ReversalGuards.check(cash400, loan, ReversalKind.CORRECTION, today, settings, repos))
            .doesNotThrowAnyException();

        when(appSettings.getLong(ReversalSettings.REVERSAL_WINDOW_DAYS)).thenReturn(7L);
        BusinessLoanReceipt cash7 = receipt(2L, loan.getId(), PaymentMode.CASH, today.minusDays(7), null);
        assertThatCode(() ->
            ReversalGuards.check(cash7, loan, ReversalKind.CORRECTION, today, settings, repos))
            .doesNotThrowAnyException();

        BusinessLoanReceipt cash8 = receipt(3L, loan.getId(), PaymentMode.CASH, today.minusDays(8), null);
        assertThatThrownBy(() ->
            ReversalGuards.check(cash8, loan, ReversalKind.CORRECTION, today, settings, repos))
            .isInstanceOf(ConflictException.class)
            .extracting(e -> ((ConflictException) e).getCode())
            .isEqualTo("REVERSAL_WINDOW_PASSED");

        when(appSettings.getLong(ReversalSettings.BOUNCE_WINDOW_DAYS)).thenReturn(30L);
        BusinessLoanReceipt chq30 = receipt(4L, loan.getId(), PaymentMode.CHEQUE, today.minusDays(30), null);
        assertThatCode(() ->
            ReversalGuards.check(chq30, loan, ReversalKind.CHEQUE_BOUNCE, today, settings, repos))
            .doesNotThrowAnyException();

        BusinessLoanReceipt chq31 = receipt(5L, loan.getId(), PaymentMode.CHEQUE, today.minusDays(31), null);
        assertThatThrownBy(() ->
            ReversalGuards.check(chq31, loan, ReversalKind.CHEQUE_BOUNCE, today, settings, repos))
            .isInstanceOf(ConflictException.class)
            .extracting(e -> ((ConflictException) e).getCode())
            .isEqualTo("REVERSAL_WINDOW_PASSED");
    }

    @Test // U2
    void state() {
        LocalDate today = LocalDate.of(2026, 2, 22);
        when(appSettings.getLong(ReversalSettings.REVERSAL_WINDOW_DAYS)).thenReturn(0L);
        when(appSettings.getLong(ReversalSettings.BOUNCE_WINDOW_DAYS)).thenReturn(0L);
        BusinessLoanAccount loan = activeLoan(10L);

        BusinessLoanReceipt reversalRow = receipt(1L, loan.getId(), PaymentMode.CASH, today, 99L);
        assertThatThrownBy(() ->
            ReversalGuards.check(reversalRow, loan, ReversalKind.CORRECTION, today, settings, repos))
            .isInstanceOf(ConflictException.class)
            .extracting(e -> ((ConflictException) e).getCode())
            .isEqualTo("RECEIPT_IS_REVERSAL");

        BusinessLoanReceipt alreadyReversed = receipt(2L, loan.getId(), PaymentMode.CASH, today, null);
        when(receiptRepo.existsByReversesReceiptId(2L)).thenReturn(true);
        assertThatThrownBy(() ->
            ReversalGuards.check(alreadyReversed, loan, ReversalKind.CORRECTION, today, settings, repos))
            .isInstanceOf(ConflictException.class)
            .extracting(e -> ((ConflictException) e).getCode())
            .isEqualTo("RECEIPT_ALREADY_REVERSED");

        BusinessLoanReceipt upiReceipt = receipt(3L, loan.getId(), PaymentMode.UPI, today, null);
        assertThatThrownBy(() ->
            ReversalGuards.check(upiReceipt, loan, ReversalKind.CHEQUE_BOUNCE, today, settings, repos))
            .isInstanceOf(ConflictException.class)
            .extracting(e -> ((ConflictException) e).getCode())
            .isEqualTo("NOT_A_CHEQUE");

        BusinessLoanReceipt normal = receipt(4L, loan.getId(), PaymentMode.CASH, today, null);
        when(requestRepo.findFirstByReceiptIdAndStatus(4L, ReversalStatus.PENDING)).thenReturn(Optional.empty());

        for (LoanStatus blocked : List.of(LoanStatus.WRITTEN_OFF, LoanStatus.FORECLOSED)) {
            loan.setStatus(blocked);
            assertThatThrownBy(() ->
                ReversalGuards.check(normal, loan, ReversalKind.CORRECTION, today, settings, repos))
                .isInstanceOf(ConflictException.class)
                .extracting(e -> ((ConflictException) e).getCode())
                .isEqualTo("LOAN_NOT_REVERSIBLE");
        }

        loan.setStatus(LoanStatus.CLOSED);
        assertThatCode(() ->
            ReversalGuards.check(normal, loan, ReversalKind.CORRECTION, today, settings, repos))
            .doesNotThrowAnyException();

        BusinessLoanAllocation chargeAlloc = new BusinessLoanAllocation();
        chargeAlloc.setReceiptId(4L);
        chargeAlloc.setChargeId(77L);
        chargeAlloc.setAmount(new BigDecimal("50.00"));
        when(allocationRepo.findByReceiptId(4L)).thenReturn(List.of(chargeAlloc));
        when(chargeRepo.findReversedChargeIds(loan.getId())).thenReturn(List.of(77L));

        assertThatThrownBy(() ->
            ReversalGuards.check(normal, loan, ReversalKind.CORRECTION, today, settings, repos))
            .isInstanceOf(ConflictException.class)
            .extracting(e -> ((ConflictException) e).getCode())
            .isEqualTo("RECEIPT_CHARGE_WAIVED");
    }

    private static BusinessLoanAccount activeLoan(Long id) {
        BusinessLoanAccount loan = new BusinessLoanAccount();
        loan.setId(id);
        loan.setLoanNumber("BL-0001");
        loan.setBranchId(1L);
        loan.setStatus(LoanStatus.ACTIVE);
        return loan;
    }

    private static BusinessLoanReceipt receipt(
        Long id, Long loanId, PaymentMode mode, LocalDate date, Long reversesId
    ) {
        BusinessLoanReceipt r = new BusinessLoanReceipt();
        r.setId(id);
        r.setLoanId(loanId);
        r.setMode(mode);
        r.setReceiptDate(date);
        r.setReversesReceiptId(reversesId);
        return r;
    }
}
