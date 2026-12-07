package com.shreenidhi.microfin.architecture.fixtures;

import org.springframework.scheduling.annotation.Scheduled;

/** Negative fixture verifying ArchUnit catches @Scheduled classes that do not use JobRunner. */
public class ScheduledWithoutJobRunnerFixture {

    @Scheduled(cron = "0 0 1 * * *", zone = "Asia/Kolkata")
    public void run() {
    }
}

