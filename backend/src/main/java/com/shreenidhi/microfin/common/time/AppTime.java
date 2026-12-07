package com.shreenidhi.microfin.common.time;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;

/** Canonical application time helpers locked to India Standard Time (Asia/Kolkata). */
public final class AppTime {

    public static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    private AppTime() {
    }

    public static LocalDate today(Clock clock) {
        return LocalDate.now(clock.withZone(IST));
    }

    public static LocalDateTime now(Clock clock) {
        return LocalDateTime.now(clock.withZone(IST));
    }

    public static Instant instant(Clock clock) {
        return clock.instant();
    }
}

