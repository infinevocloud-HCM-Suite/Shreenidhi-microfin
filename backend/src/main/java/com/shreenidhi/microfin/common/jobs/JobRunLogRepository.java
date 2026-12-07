package com.shreenidhi.microfin.common.jobs;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Repository for {@link JobRunLog}. */
public interface JobRunLogRepository extends JpaRepository<JobRunLog, Long> {

    Optional<JobRunLog> findByJobNameAndRunDate(String jobName, LocalDate runDate);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
        UPDATE JobRunLog j
        SET j.status = com.shreenidhi.microfin.common.jobs.JobRunStatus.RUNNING,
            j.startedAt = :startedAt,
            j.finishedAt = null,
            j.attempts = j.attempts + 1,
            j.updatedAt = :startedAt,
            j.updatedBy = :actorId
        WHERE j.id = :id AND j.status = :expectedStatus
        """)
    int tryTakeOver(
        @Param("id") Long id,
        @Param("expectedStatus") JobRunStatus expectedStatus,
        @Param("startedAt") LocalDateTime startedAt,
        @Param("actorId") Long actorId
    );
}

