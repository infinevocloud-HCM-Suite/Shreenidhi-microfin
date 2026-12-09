package com.shreenidhi.microfin.core.auth;

import com.shreenidhi.microfin.common.jobs.JobResult;
import com.shreenidhi.microfin.common.jobs.JobRunner;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.identity.domain.RefreshTokenRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Daily job deleting refresh-token rows whose expiry is older than 30 days (T-04 rule 15). */
@Component
@RequiredArgsConstructor
public class RefreshTokenPurgeJob {

    public static final String JOB_NAME = "refresh-token-purge";

    private final JobRunner jobRunner;
    private final RefreshTokenRepository refreshTokenRepository;
    private final AuthProperties authProperties;
    private final Clock clock;

    @Scheduled(cron = "0 30 2 * * *", zone = "Asia/Kolkata")
    public JobResult run() {
        return jobRunner.runOnce(JOB_NAME, AppTime.today(clock), () -> {
            LocalDateTime cutoff = AppTime.now(clock).minusDays(authProperties.getRefresh().getPurgeAfterDays());
            int deleted = refreshTokenRepository.deleteExpiredBefore(cutoff);
            return JobResult.ran(deleted);
        });
    }
}
