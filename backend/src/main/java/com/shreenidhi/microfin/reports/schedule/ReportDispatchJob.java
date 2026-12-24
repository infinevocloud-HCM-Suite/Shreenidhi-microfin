package com.shreenidhi.microfin.reports.schedule;

import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.common.jobs.JobRunner;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.notify.OutboxRowProcessor;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Scheduled dispatcher running every 15 minutes IST for due {@code report_schedule} rows (T-26 rule 14). */
@Slf4j
@Component
@Profile("!migrate")
@RequiredArgsConstructor
public class ReportDispatchJob {

    private static final DateTimeFormatter SLOT_HHMM = DateTimeFormatter.ofPattern("HHmm");

    private final JobRunner jobRunner;
    private final ReportScheduleRepository scheduleRepository;
    private final ScheduledReportRunner runner;
    private final Clock clock;

    @Scheduled(cron = "0 */15 * * * *", zone = "Asia/Kolkata")
    public void dispatchDueSchedules() {
        LocalDateTime now = AppTime.now(clock);
        List<ReportSchedule> due = scheduleRepository.findDue(now);
        for (ReportSchedule schedule : due) {
            LocalDateTime slot = schedule.getNextRunAt();
            String jobName = "report-dispatch:" + schedule.getId() + ":" + slot.format(SLOT_HHMM);
            try {
                jobRunner.runOnce(jobName, slot.toLocalDate(), () -> runner.runSlot(schedule.getId(), slot));
            } catch (RuleViolationException ex) {
                boolean permanent = "EXPORT_LIMIT_EXCEEDED".equals(ex.getCode());
                String reasonCode = permanent ? "EXPORT_LIMIT_EXCEEDED" : OutboxRowProcessor.formatSafeError(ex);
                log.warn("Scheduled report {} slot {} failed ({})", schedule.getId(), slot, reasonCode);
                jobRunner.runAsActor(() -> {
                    runner.recordFailure(schedule.getId(), slot, permanent, reasonCode);
                    return null;
                });
            } catch (RuntimeException ex) {
                String reasonCode = OutboxRowProcessor.formatSafeError(ex);
                log.warn("Scheduled report {} slot {} failed ({})", schedule.getId(), slot, reasonCode);
                jobRunner.runAsActor(() -> {
                    runner.recordFailure(schedule.getId(), slot, false, reasonCode);
                    return null;
                });
            }
        }
    }
}
