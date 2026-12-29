package com.shreenidhi.microfin.core.auth;

import com.shreenidhi.microfin.common.jobs.JobResult;
import com.shreenidhi.microfin.common.jobs.JobRunner;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.identity.domain.PasswordResetTokenRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Daily job deleting password-reset token rows expired for more than 30 days (T-40 rule 11). */
@Component
@RequiredArgsConstructor
public class PasswordResetPurgeJob {

    public static final String JOB_NAME = "password-reset-purge";

    private final JobRunner jobRunner;
    private final PasswordResetTokenRepository tokenRepository;
    private final AuthProperties authProperties;
    private final Clock clock;

    @Scheduled(cron = "0 45 2 * * *", zone = "Asia/Kolkata")
    public JobResult run() {
        return jobRunner.runOnce(JOB_NAME, AppTime.today(clock), () -> {
            LocalDateTime cutoff = AppTime.now(clock).minusDays(authProperties.getPasswordReset().getPurgeAfterDays());
            return tokenRepository.deleteExpiredBefore(cutoff);
        });
    }
}
