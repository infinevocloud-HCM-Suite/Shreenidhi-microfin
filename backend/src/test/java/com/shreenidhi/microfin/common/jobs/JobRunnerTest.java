package com.shreenidhi.microfin.common.jobs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.shreenidhi.microfin.common.security.JobActor;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.common.time.AppTime;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.support.TransactionOperations;

class JobRunnerTest {

    private static final LocalDate RUN_DATE = LocalDate.of(2026, 12, 7);
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-07T07:00:00Z"), AppTime.IST);

    private JobRunLogRepository repository;
    private JobRunner runner;

    @BeforeEach
    void setUp() {
        repository = mock(JobRunLogRepository.class);
        JobProperties props = new JobProperties();
        props.setStaleAfter(Duration.ofHours(6));
        runner = new JobRunner(repository, TransactionOperations.withoutTransaction(), CLOCK, props);
        JobActor.clear();
    }

    @Test
    void skipsWhenExistingRowIsSuccess() {
        when(repository.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("dup"));
        JobRunLog existing = row(10L, JobRunStatus.SUCCESS, AppTime.now(CLOCK).minusMinutes(5));
        when(repository.findByJobNameAndRunDate("penalty.job", RUN_DATE)).thenReturn(Optional.of(existing));

        AtomicBoolean ran = new AtomicBoolean(false);
        JobResult result = runner.runOnce("penalty.job", RUN_DATE, () -> {
            ran.set(true);
            return 1;
        });

        assertThat(result.isSkipped()).isTrue();
        assertThat(result.reason()).isEqualTo("already-success");
        assertThat(ran).isFalse();
        assertThat(JobActor.get()).isEmpty();
        verify(repository, never()).tryTakeOver(any(), any(), any(), any());
    }

    @Test
    void skipsWhenExistingRowIsFreshRunning() {
        when(repository.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("dup"));
        JobRunLog existing = row(11L, JobRunStatus.RUNNING, AppTime.now(CLOCK).minusHours(1));
        when(repository.findByJobNameAndRunDate("penalty.job", RUN_DATE)).thenReturn(Optional.of(existing));

        JobResult result = runner.runOnce("penalty.job", RUN_DATE, () -> 1);

        assertThat(result.isSkipped()).isTrue();
        assertThat(result.reason()).isEqualTo("already-running");
        assertThat(JobActor.get()).isEmpty();
        verify(repository, never()).tryTakeOver(any(), any(), any(), any());
    }

    @Test
    void takesOverFailedOrStaleRunningRows() {
        when(repository.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("dup"));

        JobRunLog failed = row(12L, JobRunStatus.FAILED, AppTime.now(CLOCK).minusMinutes(10));
        when(repository.findByJobNameAndRunDate("penalty.job", RUN_DATE)).thenReturn(Optional.of(failed));
        when(repository.findById(12L)).thenReturn(Optional.of(failed));
        when(repository.tryTakeOver(12L, JobRunStatus.FAILED, AppTime.now(CLOCK), SystemUser.ID)).thenReturn(1);

        JobResult failedTakeOver = runner.runOnce("penalty.job", RUN_DATE, () -> 5);
        assertThat(failedTakeOver.isRan()).isTrue();
        assertThat(failedTakeOver.rowsAffected()).isEqualTo(5);

        JobRunLog stale = row(13L, JobRunStatus.RUNNING, AppTime.now(CLOCK).minusHours(7));
        when(repository.findByJobNameAndRunDate("stale.job", RUN_DATE)).thenReturn(Optional.of(stale));
        when(repository.findById(13L)).thenReturn(Optional.of(stale));
        when(repository.tryTakeOver(13L, JobRunStatus.RUNNING, AppTime.now(CLOCK), SystemUser.ID)).thenReturn(1);

        JobResult staleTakeOver = runner.runOnce("stale.job", RUN_DATE, () -> 3);
        assertThat(staleTakeOver.isRan()).isTrue();
        assertThat(staleTakeOver.rowsAffected()).isEqualTo(3);
        assertThat(JobActor.get()).isEmpty();
    }

    @Test
    void marksFailedWithMaskedMessageRethrowsAndClearsJobActor() {
        JobRunLog created = row(20L, JobRunStatus.RUNNING, AppTime.now(CLOCK));
        when(repository.saveAndFlush(any())).thenReturn(created);
        when(repository.findById(20L)).thenReturn(Optional.of(created));

        assertThatThrownBy(() -> runner.runOnce("broken.job", RUN_DATE, () -> {
            assertThat(JobActor.get()).contains(SystemUser.ID);
            throw new IllegalStateException("Boom for aadhaar 123456789012");
        }))
            .isInstanceOf(IllegalStateException.class);

        assertThat(created.getStatus()).isEqualTo(JobRunStatus.FAILED);
        assertThat(created.getMessage()).contains("••••••••9012").doesNotContain("123456789012");
        assertThat(JobActor.get()).isEmpty();
    }

    @Test
    void skipsWithTakeoverLostWhenAnotherCopyWinsTheUpdate() {
        when(repository.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("dup"));
        JobRunLog failed = row(14L, JobRunStatus.FAILED, AppTime.now(CLOCK).minusMinutes(10));
        when(repository.findByJobNameAndRunDate("penalty.job", RUN_DATE)).thenReturn(Optional.of(failed));
        when(repository.tryTakeOver(14L, JobRunStatus.FAILED, AppTime.now(CLOCK), SystemUser.ID)).thenReturn(0);

        JobResult result = runner.runOnce("penalty.job", RUN_DATE, () -> 1);

        assertThat(result.isSkipped()).isTrue();
        assertThat(result.reason()).isEqualTo("takeover-lost");
    }

    @Test
    void integrityErrorThatIsNotADuplicateIsRethrownNotSkipped() {
        DataIntegrityViolationException tooLong = new DataIntegrityViolationException("Data too long for column 'job_name'");
        when(repository.saveAndFlush(any())).thenThrow(tooLong);
        when(repository.findByJobNameAndRunDate(any(), any())).thenReturn(Optional.empty());

        AtomicBoolean ran = new AtomicBoolean(false);
        assertThatThrownBy(() -> runner.runOnce("x".repeat(81), RUN_DATE, () -> {
            ran.set(true);
            return 1;
        })).isSameAs(tooLong);

        assertThat(ran).isFalse();
        assertThat(JobActor.get()).isEmpty();
    }

    @Test
    void bodyExceptionSurvivesWhenFailedStatusCannotBeWritten() {
        JobRunLog created = row(21L, JobRunStatus.RUNNING, AppTime.now(CLOCK));
        when(repository.saveAndFlush(any())).thenReturn(created);
        when(repository.findById(21L)).thenThrow(new IllegalStateException("db down"));
        IllegalArgumentException bodyFailure = new IllegalArgumentException("body failed");

        assertThatThrownBy(() -> runner.runOnce("broken.job", RUN_DATE, () -> {
            throw bodyFailure;
        }))
            .isSameAs(bodyFailure)
            .satisfies(ex -> assertThat(ex.getSuppressed()).hasSize(1));

        assertThat(JobActor.get()).isEmpty();
    }

    private static JobRunLog row(Long id, JobRunStatus status, LocalDateTime startedAt) {
        JobRunLog logRow = new JobRunLog();
        logRow.setId(id);
        logRow.setJobName("job");
        logRow.setRunDate(RUN_DATE);
        logRow.setStatus(status);
        logRow.setStartedAt(startedAt);
        return logRow;
    }
}

