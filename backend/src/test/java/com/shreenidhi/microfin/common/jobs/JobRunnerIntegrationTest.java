package com.shreenidhi.microfin.common.jobs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.common.security.JobActor;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.common.time.AppTime;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@Import({TestcontainersConfiguration.class, JobRunnerIntegrationTest.FixedClockConfig.class})
@ActiveProfiles("test")
class JobRunnerIntegrationTest {

    private static final Instant FIXED_INSTANT = Instant.parse("2026-12-07T07:00:00Z"); // 12:30 IST
    private static final LocalDateTime FIXED_IST = LocalDateTime.of(2026, 12, 7, 12, 30, 0);

    @TestConfiguration(proxyBeanMethods = false)
    static class FixedClockConfig {

        @Bean
        @Primary
        Clock fixedTestClock() {
            return Clock.fixed(FIXED_INSTANT, AppTime.IST);
        }
    }

    @Autowired
    JobRunner jobRunner;

    @Autowired
    JobRunLogRepository repository;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @BeforeEach
    void cleanTable() {
        jdbcTemplate.execute("DELETE FROM sn_core.job_run_log");
        SecurityContextHolder.clearContext();
        JobActor.clear();
    }

    @Test
    void parallelRunsAllowOnlyOneExecution() throws Exception {
        LocalDate runDate = LocalDate.of(2026, 12, 7);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);

        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Future<JobResult> f1 = pool.submit(() -> {
                ready.countDown();
                start.await();
                return jobRunner.runOnce("parallel.job", runDate, () -> 7);
            });
            Future<JobResult> f2 = pool.submit(() -> {
                ready.countDown();
                start.await();
                return jobRunner.runOnce("parallel.job", runDate, () -> 7);
            });

            ready.await();
            start.countDown();

            List<JobResult> results = List.of(f1.get(), f2.get());
            assertThat(results).filteredOn(JobResult::isRan).hasSize(1);
            assertThat(results).filteredOn(JobResult::isSkipped).hasSize(1);
        }

        JobRunLog saved = repository.findByJobNameAndRunDate("parallel.job", runDate).orElseThrow();
        assertThat(saved.getStatus()).isEqualTo(JobRunStatus.SUCCESS);
        assertThat(saved.getRowsAffected()).isEqualTo(7);
        assertThat(saved.getAttempts()).isEqualTo(1);
    }

    @Test
    void failedRunLogsMaskedMessageAndSecondRunTakesOver() {
        LocalDate runDate = LocalDate.of(2026, 12, 8);

        assertThatThrownBy(() -> jobRunner.runOnce("retry.job", runDate, () -> {
            throw new IllegalStateException("Failure for 123456789012");
        }))
            .isInstanceOf(IllegalStateException.class);

        JobRunLog failed = repository.findByJobNameAndRunDate("retry.job", runDate).orElseThrow();
        assertThat(failed.getStatus()).isEqualTo(JobRunStatus.FAILED);
        assertThat(failed.getMessage()).contains("••••••••9012").doesNotContain("123456789012");

        JobResult retry = jobRunner.runOnce("retry.job", runDate, () -> 4);
        assertThat(retry.isRan()).isTrue();
        assertThat(retry.rowsAffected()).isEqualTo(4);

        JobRunLog succeeded = repository.findByJobNameAndRunDate("retry.job", runDate).orElseThrow();
        assertThat(succeeded.getStatus()).isEqualTo(JobRunStatus.SUCCESS);
        assertThat(succeeded.getAttempts()).isEqualTo(2);
    }

    @Test
    void auditedColumnsAreFilledOnInsertAndUpdateBySystemUser() {
        LocalDate runDate = LocalDate.of(2026, 12, 9);
        AtomicReference<Map<String, Object>> duringRun = new AtomicReference<>();

        JobResult result = jobRunner.runOnce("audit.job", runDate, () -> {
            duringRun.set(jdbcTemplate.queryForMap(
                "SELECT created_by, created_at, updated_by, updated_at FROM sn_core.job_run_log WHERE job_name = 'audit.job'"));
            return 2;
        });

        assertThat(result.isRan()).isTrue();
        assertThat(((Number) duringRun.get().get("created_by")).longValue()).isEqualTo(SystemUser.ID);
        assertThat(asLocalDateTime(duringRun.get().get("created_at"))).isEqualTo(FIXED_IST);
        assertThat(duringRun.get().get("updated_by")).isNull();
        assertThat(duringRun.get().get("updated_at")).isNull();

        Map<String, Object> afterRun = jdbcTemplate.queryForMap(
            "SELECT updated_by, updated_at FROM sn_core.job_run_log WHERE job_name = 'audit.job'");
        assertThat(((Number) afterRun.get("updated_by")).longValue()).isEqualTo(SystemUser.ID);
        assertThat(asLocalDateTime(afterRun.get("updated_at"))).isEqualTo(FIXED_IST);
    }

    private static LocalDateTime asLocalDateTime(Object value) {
        if (value instanceof LocalDateTime ldt) {
            return ldt;
        }
        if (value instanceof Timestamp ts) {
            return ts.toLocalDateTime();
        }
        throw new AssertionError("Unexpected datetime value: " + value);
    }

    @Test
    void savingAuditedEntityWithoutUserOrJobActorFails() {
        JobRunLog orphan = new JobRunLog();
        orphan.setJobName("orphan.job");
        orphan.setRunDate(LocalDate.of(2026, 12, 10));
        orphan.setStatus(JobRunStatus.RUNNING);
        orphan.setStartedAt(FIXED_IST);

        assertThatThrownBy(() -> repository.saveAndFlush(orphan))
            .hasRootCauseInstanceOf(IllegalStateException.class);
        assertThat(repository.findByJobNameAndRunDate("orphan.job", LocalDate.of(2026, 12, 10))).isEmpty();
    }
}

