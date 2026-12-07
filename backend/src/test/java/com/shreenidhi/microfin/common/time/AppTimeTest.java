package com.shreenidhi.microfin.common.time;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class AppTimeTest {

    @Test
    void usesIstEvenWhenClockZoneDiffers() {
        // 2026-12-31T23:30+05:30 is 2026-12-31T18:00Z, and 2027-01-01 in +09:00
        Instant instant = Instant.parse("2026-12-31T18:00:00Z");
        Clock fixedUtc = Clock.fixed(instant, ZoneOffset.UTC);

        assertThat(AppTime.today(fixedUtc)).isEqualTo(LocalDate.of(2026, 12, 31));
        assertThat(AppTime.now(fixedUtc).toLocalTime()).hasHour(23).hasMinute(30);
    }
}

