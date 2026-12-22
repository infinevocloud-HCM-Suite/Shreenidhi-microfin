package com.shreenidhi.microfin.ledger.handover;

import com.shreenidhi.microfin.common.money.Money;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.settings.AppSettings;
import com.shreenidhi.microfin.ledger.domain.PaymentMode;
import java.math.BigDecimal;
import java.time.Clock;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** Enforces {@code cash.limit_per_agent} before posting a CASH receipt on the screen path (T-37 rules 4–6). */
@Service
@RequiredArgsConstructor
public class CashLimitGuard {

    public static final String SETTING_KEY = "cash.limit_per_agent";

    private final CashInHand cashInHand;
    private final AppSettings appSettings;
    private final Clock clock;

    public void check(Long collectedBy, PaymentMode mode, BigDecimal amount) {
        if (mode != PaymentMode.CASH) {
            return;
        }
        Objects.requireNonNull(collectedBy, "collectedBy must not be null");
        Objects.requireNonNull(amount, "amount must not be null");

        BigDecimal limit = Money.scale(appSettings.getDecimal(SETTING_KEY));
        if (limit.compareTo(BigDecimal.ZERO) <= 0) {
            return;
        }

        BigDecimal held = cashInHand.total(collectedBy, AppTime.today(clock));
        BigDecimal scaledAmount = Money.scale(amount);
        if (held.add(scaledAmount).compareTo(limit) > 0) {
            throw CashHandoverException.cashLimitExceeded(held, limit, scaledAmount);
        }
    }
}
