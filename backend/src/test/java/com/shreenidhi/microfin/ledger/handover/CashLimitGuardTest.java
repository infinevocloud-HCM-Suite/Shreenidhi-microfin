package com.shreenidhi.microfin.ledger.handover;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.shreenidhi.microfin.common.error.ConflictException;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.settings.AppSettings;
import com.shreenidhi.microfin.ledger.domain.PaymentMode;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Unit tests U1 for {@link CashLimitGuard}. */
class CashLimitGuardTest {

    private static final Clock FIXED_CLOCK =
        Clock.fixed(Instant.parse("2026-02-20T05:00:00Z"), AppTime.IST);
    private static final LocalDate TODAY = LocalDate.of(2026, 2, 20);

    private CashInHand cashInHand;
    private AppSettings appSettings;
    private CashLimitGuard guard;

    @BeforeEach
    void setup() {
        cashInHand = mock(CashInHand.class);
        appSettings = mock(AppSettings.class);
        guard = new CashLimitGuard(cashInHand, appSettings, FIXED_CLOCK);
    }

    @Test // U1
    void enforcesLimitOnCashOnlyWhenPositive() {
        // limit 0 -> no check
        when(appSettings.getDecimal(CashLimitGuard.SETTING_KEY)).thenReturn(BigDecimal.ZERO);
        guard.check(7L, PaymentMode.CASH, new BigDecimal("50000.00"));
        verifyNoInteractions(cashInHand);

        // UPI any amount -> pass without reading cashInHand
        when(appSettings.getDecimal(CashLimitGuard.SETTING_KEY)).thenReturn(new BigDecimal("20000.00"));
        guard.check(7L, PaymentMode.UPI, new BigDecimal("50000.00"));
        verifyNoInteractions(cashInHand);

        // held 19 500 + 500 CASH = limit 20 000 -> pass
        when(cashInHand.total(7L, TODAY)).thenReturn(new BigDecimal("19500.00"));
        guard.check(7L, PaymentMode.CASH, new BigDecimal("500.00"));

        // held 19 500 + 600 CASH > limit 20 000 -> 409 CASH_LIMIT_EXCEEDED with held/limit/amount
        assertThatThrownBy(() -> guard.check(7L, PaymentMode.CASH, new BigDecimal("600.00")))
            .isInstanceOf(ConflictException.class)
            .satisfies(ex -> {
                ConflictException ce = (ConflictException) ex;
                assertThat(ce.getCode()).isEqualTo(CashHandoverException.CASH_LIMIT_EXCEEDED);
                assertThat(ce.getProperties())
                    .containsEntry("held", new BigDecimal("19500.00"))
                    .containsEntry("limit", new BigDecimal("20000.00"))
                    .containsEntry("amount", new BigDecimal("600.00"));
            });
    }
}
