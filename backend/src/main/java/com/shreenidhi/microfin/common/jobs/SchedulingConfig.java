package com.shreenidhi.microfin.common.jobs;

import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Scheduling is off in the Flyway migration job ({@code migrate} profile, T-30 rule 19), so no
 * scheduled job runs while migrations are applied; everywhere else it is on as before (T-00).
 */
@Configuration
@EnableScheduling
@Profile("!migrate")
public class SchedulingConfig {
}
