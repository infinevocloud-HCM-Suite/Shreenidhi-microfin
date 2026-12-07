package com.shreenidhi.microfin.architecture.fixtures;

import java.time.LocalDate;

/** Negative fixture verifying ArchUnit catches zero-arg java.time.*.now() calls. */
public class ClockViolationFixture {

    public LocalDate badToday() {
        return LocalDate.now();
    }
}

