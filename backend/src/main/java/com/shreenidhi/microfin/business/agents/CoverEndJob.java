package com.shreenidhi.microfin.business.agents;

import com.shreenidhi.microfin.business.agents.domain.AgentLoanAssignmentRepository;
import com.shreenidhi.microfin.common.jobs.JobResult;
import com.shreenidhi.microfin.common.jobs.JobRunner;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.audit.AuditEvent;
import com.shreenidhi.microfin.core.audit.AuditLogService;
import com.shreenidhi.microfin.core.audit.domain.AuditAction;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Nightly job ending expired temporary covers and assignments on closed/foreclosed loans (rules 14–15). */
@Slf4j
@Component
@RequiredArgsConstructor
public class CoverEndJob {

    public static final String JOB_NAME = "agent-cover-end";

    private final JobRunner jobRunner;
    private final AgentLoanAssignmentRepository assignmentRepository;
    private final CoverEndWorker worker;
    private final AuditLogService auditLogService;
    private final PlatformTransactionManager txManager;
    private final Clock clock;

    @Scheduled(cron = "0 15 0 * * *", zone = "Asia/Kolkata")
    public JobResult run() {
        LocalDate today = AppTime.today(clock);
        return jobRunner.runOnce(JOB_NAME, today, () -> runForDate(today));
    }

    private int runForDate(LocalDate today) {
        int reverted = 0;
        List<Long> dueIds = assignmentRepository.findDueCovers(today);
        for (Long id : dueIds) {
            try {
                if (worker.revertOne(id, today)) {
                    reverted++;
                }
            } catch (RuntimeException ex) {
                log.warn("agent-cover-end revert failed assignmentId={}: {}", id, ex.getMessage());
            }
        }

        int closed = 0;
        List<Long> closedIds = assignmentRepository.findOpenOnClosedLoans();
        for (Long id : closedIds) {
            try {
                if (worker.endClosed(id)) {
                    closed++;
                }
            } catch (RuntimeException ex) {
                log.warn("agent-cover-end close failed assignmentId={}: {}", id, ex.getMessage());
            }
        }

        int total = reverted + closed;
        int finalReverted = reverted;
        int finalClosed = closed;
        new TransactionTemplate(txManager).executeWithoutResult(status ->
            auditLogService.record(new AuditEvent(
                "sn_business",
                "agent_loan_assignment",
                0L,
                AuditAction.UPDATE,
                null,
                Map.of(
                    "operation", "AGENT_ASSIGNMENT_COVER_END_JOB",
                    "runDate", today.toString(),
                    "revertedCount", finalReverted,
                    "closedCount", finalClosed,
                    "totalEnded", total
                ),
                "Nightly agent-cover-end job"
            ))
        );
        return total;
    }
}
