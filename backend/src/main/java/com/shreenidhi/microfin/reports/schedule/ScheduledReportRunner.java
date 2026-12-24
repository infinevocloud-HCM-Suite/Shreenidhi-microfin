package com.shreenidhi.microfin.reports.schedule;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.common.files.FileCategory;
import com.shreenidhi.microfin.common.files.FileStore;
import com.shreenidhi.microfin.common.files.StoredFile;
import com.shreenidhi.microfin.common.reports.DownloadLogPort;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.masters.BranchReadService;
import com.shreenidhi.microfin.core.notify.OutboxMailPayload;
import com.shreenidhi.microfin.core.notify.OutboxMailPayload.AttachmentRef;
import com.shreenidhi.microfin.core.notify.OutboxService;
import com.shreenidhi.microfin.core.notify.ReportAlertService;
import com.shreenidhi.microfin.core.notify.domain.Channel;
import com.shreenidhi.microfin.reports.ReportCode;
import com.shreenidhi.microfin.reports.api.RunNowResponse;
import com.shreenidhi.microfin.reports.export.ExportDocument;
import com.shreenidhi.microfin.reports.export.ExportFormat;
import com.shreenidhi.microfin.reports.export.ReportExporter;
import com.shreenidhi.microfin.reports.query.AgentEfficiencyReportService;
import com.shreenidhi.microfin.reports.query.DailyCollectionReportService;
import com.shreenidhi.microfin.reports.query.LoanReportService;
import com.shreenidhi.microfin.reports.query.OverdueEmiReportService;
import com.shreenidhi.microfin.reports.schedule.SchedulePeriod.DateWindow;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/** Executes scheduled and manual-run report dispatches (T-26 rule 14). */
@Service
@RequiredArgsConstructor
public class ScheduledReportRunner {

    private static final String TEMPLATE_SCHEDULED = "report-scheduled";
    private static final String XLSX_MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    private static final DateTimeFormatter PERIOD_FMT = DateTimeFormatter.ofPattern("dd-MM-yyyy");
    private static final DateTimeFormatter SLOT_FMT = DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm");

    private final ReportScheduleRepository scheduleRepository;
    private final LoanReportService loanReportService;
    private final DailyCollectionReportService dailyCollectionReportService;
    private final OverdueEmiReportService overdueEmiReportService;
    private final AgentEfficiencyReportService agentEfficiencyReportService;
    private final ReportExporter reportExporter;
    private final FileStore fileStore;
    private final OutboxService outboxService;
    private final ReportAlertService alertService;
    private final DownloadLogPort downloadLogPort;
    private final BranchReadService branchReadService;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    /** Runs one due slot inside the caller's {@code JobRunner} transaction. */
    @Transactional(propagation = Propagation.MANDATORY)
    public int runSlot(Long scheduleId, LocalDateTime slot) {
        ReportSchedule schedule = scheduleRepository.findById(scheduleId)
            .orElseThrow(() -> new NotFoundException("ReportSchedule", scheduleId));
        if (!schedule.isActive()) {
            return 0;
        }
        LocalDateTime now = AppTime.now(clock);
        RunNowResponse result = dispatch(schedule, slot.toLocalDate(), now, true);
        return result.rowCount();
    }

    /** Executes the schedule immediately for a caller request; preserves {@code nextRunAt} and {@code retryCount}. */
    @Transactional
    public RunNowResponse runNow(ReportSchedule schedule) {
        LocalDateTime now = AppTime.now(clock);
        return dispatch(schedule, now.toLocalDate(), now, false);
    }

    /** Updates retry state in an isolated transaction after a slot execution rollback; sends alert when exhausted. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordFailure(Long scheduleId, LocalDateTime slot, boolean permanent, String reasonCode) {
        ReportSchedule schedule = scheduleRepository.findById(scheduleId).orElse(null);
        if (schedule == null || !schedule.isActive()) {
            return;
        }
        int nextRetry = schedule.getRetryCount() + 1;
        int maxRetries = alertService.maxRetries();
        if (permanent || nextRetry > maxRetries) {
            LocalDateTime now = AppTime.now(clock);
            schedule.setRetryCount(0);
            schedule.setNextRunAt(NextRunCalculator.nextRunAfter(
                schedule.getFrequency(),
                schedule.getRunTime(),
                schedule.getDayOfWeek(),
                schedule.getDayOfMonth(),
                now));
            scheduleRepository.saveAndFlush(schedule);

            String branchLabel = schedule.getBranchId() == null
                ? "All branches"
                : branchReadService.nameOf(schedule.getBranchId()).orElse("Branch #" + schedule.getBranchId());
            alertService.enqueueScheduleFailureAlert(
                schedule.getReportCode().title(),
                workspaceLabel(schedule.getLoanType()),
                branchLabel,
                slot.format(SLOT_FMT) + " IST",
                reasonCode);
        } else {
            schedule.setRetryCount(nextRetry);
            scheduleRepository.saveAndFlush(schedule);
        }
    }

    private RunNowResponse dispatch(
        ReportSchedule schedule,
        LocalDate slotDate,
        LocalDateTime now,
        boolean advanceSlot
    ) {
        ScheduleFilters filters = readFilters(schedule);
        SchedulePeriod period = filters.effectivePeriod(schedule.getReportCode());
        DateWindow window = period.resolveDates(slotDate);

        BuiltReport built = buildReport(schedule, filters, window);
        if (schedule.getReportCode() == ReportCode.OVERDUE_EMI && built.rowCount() == 0) {
            schedule.setLastRunAt(now);
            if (advanceSlot) {
                schedule.setRetryCount(0);
                schedule.setNextRunAt(NextRunCalculator.nextRunAfter(
                    schedule.getFrequency(),
                    schedule.getRunTime(),
                    schedule.getDayOfWeek(),
                    schedule.getDayOfMonth(),
                    now));
            }
            scheduleRepository.saveAndFlush(schedule);
            return new RunNowResponse(0, 0);
        }

        byte[] xlsxBytes = renderXlsx(built.document());
        String fileName = schedule.getReportCode().fileSlug() + "-" + slotDate + ".xlsx";
        StoredFile stored = fileStore.put(
            FileCategory.REPORT_EXPORT,
            fileName,
            XLSX_MIME,
            new ByteArrayInputStream(xlsxBytes),
            xlsxBytes.length);

        String branchLabel = schedule.getBranchId() == null
            ? "All branches"
            : branchReadService.nameOf(schedule.getBranchId()).orElse("Branch #" + schedule.getBranchId());
        String workspace = workspaceLabel(schedule.getLoanType());
        String periodLabel = formatPeriod(window);

        Map<String, Object> model = new LinkedHashMap<>();
        model.put("reportName", schedule.getReportCode().title());
        model.put("workspace", workspace);
        model.put("branch", branchLabel);
        model.put("period", periodLabel);
        model.put("rowCount", built.rowCount());

        OutboxMailPayload payload = new OutboxMailPayload(
            schedule.getReportCode().title() + " — " + workspace + " (" + periodLabel + ")",
            model,
            new AttachmentRef(stored.key(), fileName, XLSX_MIME));

        List<String> recipients = RecipientRules.splitStored(schedule.getRecipients());
        for (String email : recipients) {
            outboxService.enqueue(Channel.EMAIL, email, TEMPLATE_SCHEDULED, payload);
        }

        Map<String, Object> logFilters = new LinkedHashMap<>();
        logFilters.put("scheduleId", schedule.getId());
        logFilters.put("period", period.name());
        if (schedule.getBranchId() != null) {
            logFilters.put("branchId", schedule.getBranchId());
        }
        downloadLogPort.record(
            schedule.getReportCode().name(),
            schedule.getLoanType(),
            "EMAIL",
            schedule.getBranchId(),
            built.rowCount(),
            logFilters);

        schedule.setLastRunAt(now);
        if (advanceSlot) {
            schedule.setRetryCount(0);
            schedule.setNextRunAt(NextRunCalculator.nextRunAfter(
                schedule.getFrequency(),
                schedule.getRunTime(),
                schedule.getDayOfWeek(),
                schedule.getDayOfMonth(),
                now));
        }
        scheduleRepository.saveAndFlush(schedule);

        return new RunNowResponse(recipients.size(), built.rowCount());
    }

    private BuiltReport buildReport(ReportSchedule s, ScheduleFilters f, DateWindow window) {
        return switch (s.getReportCode()) {
            case LOAN_REPORT -> {
                LoanReportService.ScheduledExportResult r = loanReportService.buildScheduledExport(
                    s.getLoanType(), s.getBranchId(), window.from(), window.to());
                yield new BuiltReport(r.document(), r.rowCount());
            }
            case DAILY_COLLECTION -> {
                DailyCollectionReportService.ScheduledExportResult r = dailyCollectionReportService.buildScheduledExport(
                    s.getLoanType(), s.getBranchId(), window.to());
                yield new BuiltReport(r.document(), r.rowCount());
            }
            case OVERDUE_EMI -> {
                OverdueEmiReportService.ScheduledExportResult r = overdueEmiReportService.buildScheduledExport(
                    s.getLoanType(), s.getBranchId(), window.to(),
                    f.minDaysOverdue(), f.maxDaysOverdue(), f.minOverdueAmount());
                yield new BuiltReport(r.document(), r.rowCount());
            }
            case AGENT_EFFICIENCY -> {
                AgentEfficiencyReportService.ScheduledExportResult r = agentEfficiencyReportService.buildScheduledExport(
                    s.getLoanType(), s.getBranchId(), window.from(), window.to());
                yield new BuiltReport(r.document(), r.rowCount());
            }
            default -> throw new IllegalStateException("Unsupported scheduled report: " + s.getReportCode());
        };
    }

    private byte[] renderXlsx(ExportDocument document) {
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            reportExporter.write(ExportFormat.XLSX, document, baos);
            return baos.toByteArray();
        } catch (IOException ex) {
            throw new UncheckedIOException("Failed to render scheduled XLSX export", ex);
        }
    }

    ScheduleFilters readFilters(ReportSchedule s) {
        if (s.getFiltersJson() == null || s.getFiltersJson().isBlank()) {
            return new ScheduleFilters(SchedulePeriod.defaultFor(s.getReportCode()), null, null, null);
        }
        return objectMapper.readValue(s.getFiltersJson(), ScheduleFilters.class);
    }

    private static String formatPeriod(DateWindow w) {
        if (w.from().equals(w.to())) {
            return w.to().format(PERIOD_FMT);
        }
        return w.from().format(PERIOD_FMT) + " to " + w.to().format(PERIOD_FMT);
    }

    private static String workspaceLabel(LoanType loanType) {
        return loanType == LoanType.BUSINESS ? "Business" : "Group";
    }

    private record BuiltReport(ExportDocument document, int rowCount) {
    }
}
