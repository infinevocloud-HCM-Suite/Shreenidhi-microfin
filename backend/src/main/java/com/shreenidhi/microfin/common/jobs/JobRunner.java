package com.shreenidhi.microfin.common.jobs;

import com.shreenidhi.microfin.common.logging.PiiMaskingConverter;
import com.shreenidhi.microfin.common.security.JobActor;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.common.time.AppTime;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Coordinates single-execution locking and run-history persistence in {@code sn_core.job_run_log}
 * so scheduled jobs run at most once per {@code (jobName, runDate)} across multiple app replicas.
 */
@Component
@EnableConfigurationProperties(JobProperties.class)
public class JobRunner {

    private static final Logger log = LoggerFactory.getLogger(JobRunner.class);
    private static final int MAX_MESSAGE_CHARS = 1000;

    private final JobRunLogRepository repository;
    private final TransactionOperations requiresNewTx;
    private final Clock clock;
    private final JobProperties properties;

    @Autowired
    public JobRunner(
        JobRunLogRepository repository,
        PlatformTransactionManager txManager,
        Clock clock,
        JobProperties properties
    ) {
        this(repository, requiresNewTemplate(txManager), clock, properties);
    }

    JobRunner(
        JobRunLogRepository repository,
        TransactionOperations requiresNewTx,
        Clock clock,
        JobProperties properties
    ) {
        this.repository = repository;
        this.requiresNewTx = requiresNewTx;
        this.clock = clock;
        this.properties = properties;
    }

    private static TransactionTemplate requiresNewTemplate(PlatformTransactionManager txManager) {
        TransactionTemplate template = new TransactionTemplate(txManager);
        template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return template;
    }

    public JobResult runOnce(String jobName, LocalDate runDate, JobBody body) {
        JobActor.set(SystemUser.ID);
        try {
            Optional<Long> lockId = acquireLock(jobName, runDate);
            if (lockId.isEmpty()) {
                return JobResult.skipped("already succeeded or currently running");
            }

            try {
                Integer rows = requiresNewTx.execute(status -> body.run());
                int rowsAffected = rows == null ? 0 : rows;
                markSuccess(lockId.get(), jobName, runDate, rowsAffected);
                return JobResult.ran(rowsAffected);
            } catch (RuntimeException | Error ex) {
                markFailed(lockId.get(), jobName, runDate, ex);
                throw ex;
            }
        } finally {
            JobActor.clear();
        }
    }

    private Optional<Long> acquireLock(String jobName, LocalDate runDate) {
        LocalDateTime now = AppTime.now(clock);
        try {
            JobRunLog created = requiresNewTx.execute(status -> {
                JobRunLog entry = new JobRunLog();
                entry.setJobName(jobName);
                entry.setRunDate(runDate);
                entry.setStatus(JobRunStatus.RUNNING);
                entry.setStartedAt(now);
                entry.setAttempts(1);
                return repository.saveAndFlush(entry);
            });
            return Optional.ofNullable(created == null ? null : created.getId());
        } catch (DataIntegrityViolationException duplicate) {
            return tryTakeOverExisting(jobName, runDate, now);
        }
    }

    private Optional<Long> tryTakeOverExisting(String jobName, LocalDate runDate, LocalDateTime now) {
        return requiresNewTx.execute(status -> {
            Optional<JobRunLog> found = repository.findByJobNameAndRunDate(jobName, runDate);
            if (found.isEmpty()) {
                log.info("Skipping job={} date={} reason=missing-after-conflict", jobName, runDate);
                return Optional.empty();
            }
            JobRunLog existing = found.get();
            if (existing.getStatus() == JobRunStatus.SUCCESS) {
                log.info("Skipping job={} date={} reason=already-success", jobName, runDate);
                return Optional.empty();
            }
            if (existing.getStatus() == JobRunStatus.RUNNING
                && existing.getStartedAt().isAfter(now.minus(properties.getStaleAfter()))) {
                log.info("Skipping job={} date={} reason=already-running", jobName, runDate);
                return Optional.empty();
            }
            int updated = repository.tryTakeOver(
                existing.getId(), existing.getStatus(), now, SystemUser.ID);
            if (updated == 0) {
                log.info("Skipping job={} date={} reason=takeover-lost", jobName, runDate);
                return Optional.empty();
            }
            return Optional.of(existing.getId());
        });
    }

    private void markSuccess(Long id, String jobName, LocalDate runDate, int rowsAffected) {
        requiresNewTx.executeWithoutResult(status -> {
            JobRunLog logRow = loadEntry(id, jobName, runDate);
            logRow.setStatus(JobRunStatus.SUCCESS);
            logRow.setFinishedAt(AppTime.now(clock));
            logRow.setRowsAffected(rowsAffected);
            logRow.setMessage(null);
            repository.save(logRow);
        });
    }

    private void markFailed(Long id, String jobName, LocalDate runDate, Throwable ex) {
        String masked = formatFailureMessage(ex);
        requiresNewTx.executeWithoutResult(status -> {
            JobRunLog logRow = loadEntry(id, jobName, runDate);
            logRow.setStatus(JobRunStatus.FAILED);
            logRow.setFinishedAt(AppTime.now(clock));
            logRow.setMessage(masked);
            repository.save(logRow);
        });
    }

    private JobRunLog loadEntry(Long id, String jobName, LocalDate runDate) {
        if (id != null) {
            return repository.findById(id)
                .orElseThrow(() -> new IllegalStateException("Missing job_run_log id=" + id));
        }
        return repository.findByJobNameAndRunDate(jobName, runDate)
            .orElseThrow(() -> new IllegalStateException("Missing job_run_log for " + jobName));
    }

    static String formatFailureMessage(Throwable ex) {
        String raw = ex.getMessage() == null || ex.getMessage().isBlank()
            ? ex.getClass().getName()
            : ex.getClass().getName() + ": " + ex.getMessage();
        String masked = PiiMaskingConverter.mask(raw);
        if (masked.length() > MAX_MESSAGE_CHARS) {
            return masked.substring(0, MAX_MESSAGE_CHARS);
        }
        return masked;
    }
}

