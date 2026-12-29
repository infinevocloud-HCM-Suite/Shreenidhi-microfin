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
            Lock lock = acquireLock(jobName, runDate);
            if (lock.id() == null) {
                return JobResult.skipped(lock.skipReason());
            }

            try {
                Integer rows = requiresNewTx.execute(status -> body.run());
                int rowsAffected = rows == null ? 0 : rows;
                markSuccess(lock.id(), jobName, runDate, rowsAffected);
                return JobResult.ran(rowsAffected);
            } catch (RuntimeException | Error ex) {
                try {
                    markFailed(lock.id(), jobName, runDate, ex);
                } catch (RuntimeException statusWriteFailure) {
                    // keep the job's own exception as the one the caller sees
                    ex.addSuppressed(statusWriteFailure);
                }
                throw ex;
            }
        } finally {
            JobActor.clear();
        }
    }

    /** Executes {@code body} under the {@link SystemUser#ID} actor when row-level locking replaces {@code job_run_log}. */
    public <T> T runAsActor(java.util.function.Supplier<T> body) {
        JobActor.set(SystemUser.ID);
        try {
            return body.get();
        } finally {
            JobActor.clear();
        }
    }

    /** Lock outcome: {@code id} of the job_run_log row this run owns, or null with the reason for skipping. */
    private record Lock(Long id, String skipReason) {
        static Lock owned(Long id) {
            return new Lock(id, null);
        }

        static Lock skipped(String reason) {
            return new Lock(null, reason);
        }
    }

    private Lock acquireLock(String jobName, LocalDate runDate) {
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
            if (created == null || created.getId() == null) {
                throw new IllegalStateException("job_run_log insert returned no id for " + jobName);
            }
            return Lock.owned(created.getId());
        } catch (DataIntegrityViolationException insertFailure) {
            Lock lock = tryTakeOverExisting(jobName, runDate, now);
            if (lock == null) {
                throw insertFailure;
            }
            return lock;
        }
    }

    private Lock tryTakeOverExisting(
        String jobName,
        LocalDate runDate,
        LocalDateTime now
    ) {
        return requiresNewTx.execute(status -> {
            Optional<JobRunLog> found = repository.findByJobNameAndRunDate(jobName, runDate);
            if (found.isEmpty()) {
                // not a duplicate key (e.g. job name too long): a real error, caller rethrows insertFailure
                return null;
            }
            JobRunLog existing = found.get();
            if (existing.getStatus() == JobRunStatus.SUCCESS) {
                return skip(jobName, runDate, "already-success");
            }
            if (existing.getStatus() == JobRunStatus.RUNNING
                && existing.getStartedAt().isAfter(now.minus(properties.getStaleAfter()))) {
                return skip(jobName, runDate, "already-running");
            }
            int updated = repository.tryTakeOver(
                existing.getId(), existing.getStatus(), now, SystemUser.ID);
            if (updated == 0) {
                return skip(jobName, runDate, "takeover-lost");
            }
            return Lock.owned(existing.getId());
        });
    }

    private static Lock skip(String jobName, LocalDate runDate, String reason) {
        log.info("Skipping job={} date={} reason={}", jobName, runDate, reason);
        return Lock.skipped(reason);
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

