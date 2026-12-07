package com.shreenidhi.microfin.common.persistence;

import com.shreenidhi.microfin.common.time.AppTime;
import java.time.Clock;
import java.time.temporal.TemporalAccessor;
import java.util.Optional;
import org.springframework.data.auditing.DateTimeProvider;
import org.springframework.stereotype.Component;

/** Supplies IST timestamps from the injected {@link Clock} to JPA auditing. */
@Component("clockDateTimeProvider")
public class ClockDateTimeProvider implements DateTimeProvider {

    private final Clock clock;

    public ClockDateTimeProvider(Clock clock) {
        this.clock = clock;
    }

    @Override
    public Optional<TemporalAccessor> getNow() {
        return Optional.of(AppTime.now(clock));
    }
}

