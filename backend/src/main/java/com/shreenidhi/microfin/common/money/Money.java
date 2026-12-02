package com.shreenidhi.microfin.common.money;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Money rules: scale 2, HALF_UP. Interest uses a 360-day year (30-day months). */
public final class Money {

    public static final int SCALE = 2;
    public static final RoundingMode ROUNDING = RoundingMode.HALF_UP;
    public static final int DAYS_IN_YEAR = 360;
    public static final int DAYS_IN_MONTH = 30;

    private Money() {
    }

    public static BigDecimal of(String amount) {
        return scale(new BigDecimal(amount));
    }

    public static BigDecimal scale(BigDecimal amount) {
        return amount.setScale(SCALE, ROUNDING);
    }
}
