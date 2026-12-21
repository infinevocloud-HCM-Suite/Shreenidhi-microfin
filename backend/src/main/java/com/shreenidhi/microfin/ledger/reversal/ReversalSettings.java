package com.shreenidhi.microfin.ledger.reversal;

import com.shreenidhi.microfin.core.settings.AppSettings;
import java.math.BigDecimal;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Reads receipt reversal and cheque bounce settings from {@code sn_core.app_setting} (T-38 §6). */
@Component
@RequiredArgsConstructor
public class ReversalSettings {

    public static final String REVERSAL_WINDOW_DAYS = "receipt.reversal_window_days";
    public static final String BOUNCE_WINDOW_DAYS = "receipt.bounce_window_days";
    public static final String BOUNCE_CHARGE = "receipt.bounce_charge";

    private final AppSettings appSettings;

    public long reversalWindowDays() {
        return appSettings.getLong(REVERSAL_WINDOW_DAYS);
    }

    public long bounceWindowDays() {
        return appSettings.getLong(BOUNCE_WINDOW_DAYS);
    }

    public BigDecimal bounceCharge() {
        return appSettings.getDecimal(BOUNCE_CHARGE);
    }
}
