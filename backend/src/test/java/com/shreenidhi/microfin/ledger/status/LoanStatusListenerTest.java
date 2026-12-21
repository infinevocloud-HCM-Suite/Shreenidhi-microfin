package com.shreenidhi.microfin.ledger.status;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.ledger.domain.PaymentMode;
import com.shreenidhi.microfin.ledger.posting.ReceiptPosted;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class LoanStatusListenerTest {

    @Test // T-12 U10
    void settlementReceiptSkipsApplyAfterMoney() {
        LoanStatusService statusService = mock(LoanStatusService.class);
        LoanStatusListener listener = new LoanStatusListener(
            statusService, Clock.fixed(Instant.parse("2026-02-20T05:00:00Z"), ZoneOffset.UTC));

        ReceiptPosted settlementEvent = new ReceiptPosted(
            LoanType.BUSINESS, 1L, 10L, "B001/25-26/00001", LocalDate.of(2026, 2, 20),
            new BigDecimal("9066.67"), PaymentMode.CASH, BigDecimal.ZERO, BigDecimal.ZERO,
            new BigDecimal("66.67"), new BigDecimal("9000.00"), BigDecimal.ZERO, 5L, 5L, 0, null, true);

        listener.onReceiptPosted(settlementEvent);
        verifyNoInteractions(statusService);

        ReceiptPosted normalEvent = new ReceiptPosted(
            LoanType.BUSINESS, 1L, 11L, "B001/25-26/00002", LocalDate.of(2026, 2, 20),
            new BigDecimal("1200.00"), PaymentMode.CASH, BigDecimal.ZERO, BigDecimal.ZERO,
            new BigDecimal("200.00"), new BigDecimal("1000.00"), new BigDecimal("1200.00"), 5L, 5L, 0, null, false);

        listener.onReceiptPosted(normalEvent);
        verify(statusService).applyAfterMoney(
            LoanType.BUSINESS,
            1L,
            LocalDate.of(2026, 2, 20),
            5L,
            LoanStatusService.receiptCloseReason("B001/25-26/00002"),
            "Arrears paid by receipt B001/25-26/00002");
    }
}
