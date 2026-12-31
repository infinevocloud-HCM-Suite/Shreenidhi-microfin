package com.shreenidhi.microfin.reports;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.common.files.FileCategory;
import com.shreenidhi.microfin.common.files.FileStore;
import com.shreenidhi.microfin.common.files.StoredFile;
import com.shreenidhi.microfin.common.mail.MailMessage;
import com.shreenidhi.microfin.common.mail.Mailer;
import com.shreenidhi.microfin.common.security.AccessAuthentications;
import com.shreenidhi.microfin.common.security.AccessClaims;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.security.JobActor;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.masters.domain.Branch;
import com.shreenidhi.microfin.core.masters.domain.BranchRepository;
import com.shreenidhi.microfin.core.masters.domain.Region;
import com.shreenidhi.microfin.core.masters.domain.RegionRepository;
import com.shreenidhi.microfin.core.masters.domain.State;
import com.shreenidhi.microfin.core.masters.domain.StateRepository;
import com.shreenidhi.microfin.core.notify.OutboxDispatchJob;
import com.shreenidhi.microfin.core.notify.OutboxMailPayload;
import com.shreenidhi.microfin.core.notify.OutboxMailPayload.AttachmentRef;
import com.shreenidhi.microfin.core.notify.OutboxService;
import com.shreenidhi.microfin.core.notify.domain.Channel;
import com.shreenidhi.microfin.core.notify.domain.NotificationOutbox;
import com.shreenidhi.microfin.core.notify.domain.NotificationOutboxRepository;
import com.shreenidhi.microfin.core.notify.domain.OutboxStatus;
import com.shreenidhi.microfin.reports.query.OverdueEmiReportService;
import com.shreenidhi.microfin.reports.schedule.ReportDispatchJob;
import com.shreenidhi.microfin.reports.schedule.ReportSchedule;
import com.shreenidhi.microfin.reports.schedule.ReportScheduleRepository;
import com.shreenidhi.microfin.reports.schedule.ScheduleFrequency;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Integration tests for Report Schedules CRUD/scope/optimistic locking (I8), ReportDispatchJob (I9),
 * and OutboxDispatchJob concurrent claims / retries / cleanup (I10).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class ReportScheduleAndMailIntegrationTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired MySQLContainer mysqlContainer;
    @Autowired Clock clock;

    @Autowired StateRepository stateRepository;
    @Autowired RegionRepository regionRepository;
    @Autowired BranchRepository branchRepository;
    @Autowired ReportScheduleRepository scheduleRepository;
    @Autowired NotificationOutboxRepository outboxRepository;
    @Autowired FileStore fileStore;
    @Autowired ReportDispatchJob reportDispatchJob;
    @Autowired OutboxDispatchJob outboxDispatchJob;

    @MockitoSpyBean Mailer mailer;
    @MockitoSpyBean OverdueEmiReportService overdueEmiReportService;

    private JdbcTemplate jdbc;
    private LocalDate today;
    private Branch branch1;
    private Branch branch2;

    @BeforeEach
    void setUp() {
        jdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        cleanAll();
        JobActor.set(SystemUser.ID);
        today = AppTime.today(clock);

        State st = new State();
        st.setCode("KA");
        st.setName("Karnataka");
        st = stateRepository.saveAndFlush(st);

        Region reg = new Region();
        reg.setStateId(st.getId());
        reg.setCode("BLR");
        reg.setName("Bengaluru");
        reg = regionRepository.saveAndFlush(reg);

        branch1 = saveBranch(reg.getId(), "B001", "Bengaluru Main");
        branch2 = saveBranch(reg.getId(), "B002", "Mysuru Branch");

        jdbc.update("UPDATE sn_core.app_setting SET setting_value = 'shreenidhi.in,audit.org' WHERE setting_key = 'report.email_allowed_domains'");
        jdbc.update("UPDATE sn_core.app_setting SET setting_value = '3' WHERE setting_key = 'report.email_max_retries'");
        jdbc.update("UPDATE sn_core.app_setting SET setting_value = 'alerts@shreenidhi.in' WHERE setting_key = 'report.email_alert_recipients'");
    }

    @AfterEach
    void tearDown() {
        JobActor.clear();
        cleanAll();
        jdbc.update("UPDATE sn_core.app_setting SET setting_value = NULL WHERE setting_key = 'report.email_allowed_domains'");
        jdbc.update("UPDATE sn_core.app_setting SET setting_value = NULL WHERE setting_key = 'report.email_alert_recipients'");
        jdbc.update("UPDATE sn_core.app_setting SET setting_value = '3' WHERE setting_key = 'report.email_max_retries'");
    }

    @Test // I8
    void scheduleCrudScopeDuplicateOptimisticLockDomainRuleWorkspaceAndAuditLog() throws Exception {
        Authentication allAuth = auth(1L, LoanType.BUSINESS, Set.of(branch1.getId()), Map.of(
            ReportPermissions.SCHEDULE_VIEW, DataScope.ALL,
            ReportPermissions.SCHEDULE_MANAGE, DataScope.ALL
        ));
        Authentication branchAuth = auth(2L, LoanType.BUSINESS, Set.of(branch1.getId()), Map.of(
            ReportPermissions.SCHEDULE_VIEW, DataScope.BRANCH,
            ReportPermissions.SCHEDULE_MANAGE, DataScope.BRANCH
        ));
        Authentication ownAuth = auth(3L, LoanType.BUSINESS, Set.of(branch1.getId()), Map.of(
            ReportPermissions.SCHEDULE_VIEW, DataScope.OWN,
            ReportPermissions.SCHEDULE_MANAGE, DataScope.OWN
        ));
        Authentication groupAuth = auth(1L, LoanType.GROUP, Set.of(branch1.getId()), Map.of(
            ReportPermissions.SCHEDULE_VIEW, DataScope.ALL,
            ReportPermissions.SCHEDULE_MANAGE, DataScope.ALL
        ));

        // Disallowed recipient domain -> 400 RECIPIENT_DOMAIN_NOT_ALLOWED
        mockMvc.perform(post("/api/reports/schedules")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"reportCode":"DAILY_COLLECTION","branchId":%d,"frequency":"DAILY","runTime":"08:00",
                     "recipients":["user@gmail.com"],"period":"RUN_DATE"}
                    """.formatted(branch1.getId()))
                .with(authentication(allAuth)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("RECIPIENT_DOMAIN_NOT_ALLOWED"));

        // OWN -> 403 SCOPE_NOT_ALLOWED
        mockMvc.perform(get("/api/reports/schedules").with(authentication(ownAuth)))
            .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/reports/schedules")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"reportCode":"DAILY_COLLECTION","branchId":%d,"frequency":"DAILY","runTime":"08:00",
                     "recipients":["ops@shreenidhi.in"],"period":"RUN_DATE"}
                    """.formatted(branch1.getId()))
                .with(authentication(ownAuth)))
            .andExpect(status().isForbidden());

        // BRANCH cannot create all-branches (null) or foreign branch -> 403
        mockMvc.perform(post("/api/reports/schedules")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"reportCode":"DAILY_COLLECTION","branchId":null,"frequency":"DAILY","runTime":"08:00",
                     "recipients":["ops@shreenidhi.in"],"period":"RUN_DATE"}
                    """)
                .with(authentication(branchAuth)))
            .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/reports/schedules")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"reportCode":"DAILY_COLLECTION","branchId":%d,"frequency":"DAILY","runTime":"08:00",
                     "recipients":["ops@shreenidhi.in"],"period":"RUN_DATE"}
                    """.formatted(branch2.getId()))
                .with(authentication(branchAuth)))
            .andExpect(status().isForbidden());

        // Create schedule for branch1 -> 201, loanType comes from token (BUSINESS)
        MvcResult created = mockMvc.perform(post("/api/reports/schedules")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"reportCode":"DAILY_COLLECTION","branchId":%d,"frequency":"MONTHLY","runTime":"08:30",
                     "dayOfMonth":31,"recipients":["Ops@Shreenidhi.in","ops@shreenidhi.in"],"period":"RUN_DATE"}
                    """.formatted(branch1.getId()))
                .with(authentication(branchAuth)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.loanType").value("BUSINESS"))
            .andExpect(jsonPath("$.recipients[0]").value("ops@shreenidhi.in"))
            .andExpect(jsonPath("$.recipients.length()").value(1))
            .andReturn();
        JsonNode node = objectMapper.readTree(created.getResponse().getContentAsString());
        long schedId = node.get("id").asLong();
        long version = node.get("version").asLong();

        // Duplicate -> 409 SCHEDULE_ALREADY_EXISTS
        mockMvc.perform(post("/api/reports/schedules")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"reportCode":"DAILY_COLLECTION","branchId":%d,"frequency":"DAILY","runTime":"09:00",
                     "recipients":["ops@shreenidhi.in"],"period":"RUN_DATE"}
                    """.formatted(branch1.getId()))
                .with(authentication(allAuth)))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("SCHEDULE_ALREADY_EXISTS"));

        // Other workspace (GROUP) -> 404 NOT_FOUND
        mockMvc.perform(put("/api/reports/schedules/{id}", schedId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"reportCode":"DAILY_COLLECTION","branchId":%d,"frequency":"DAILY","runTime":"09:00",
                     "recipients":["ops@shreenidhi.in"],"period":"RUN_DATE","version":%d}
                    """.formatted(branch1.getId(), version))
                .with(authentication(groupAuth)))
            .andExpect(status().isNotFound());

        // Valid update -> 200 and version increments
        MvcResult updated = mockMvc.perform(put("/api/reports/schedules/{id}", schedId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"reportCode":"DAILY_COLLECTION","branchId":%d,"frequency":"WEEKLY","runTime":"10:15",
                     "dayOfWeek":"MON","recipients":["audit@audit.org"],"period":"PREVIOUS_DAY","version":%d}
                    """.formatted(branch1.getId(), version))
                .with(authentication(branchAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.frequency").value("WEEKLY"))
            .andExpect(jsonPath("$.version").value(version + 1))
            .andReturn();

        // Stale version on PUT or toggle -> 409 CONCURRENT_MODIFICATION
        mockMvc.perform(post("/api/reports/schedules/{id}/toggle", schedId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":" + version + "}")
                .with(authentication(branchAuth)))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("CONCURRENT_MODIFICATION"));

        // Toggle with current version -> audit_log has INSERT, UPDATE, STATUS
        mockMvc.perform(post("/api/reports/schedules/{id}/toggle", schedId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":" + (version + 1) + "}")
                .with(authentication(branchAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.active").value(false));

        Integer auditRows = jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_core.audit_log WHERE table_name = 'report_schedule' AND row_id = ?",
            Integer.class, schedId);
        assertThat(auditRows).isEqualTo(3);
    }

    @Test // I9
    void reportDispatchJobLocksSlotRetriesThreeTimesAlertsSkipsEmptyOverdueAndSupportsRunNow() throws Exception {
        LocalDateTime now = AppTime.now(clock);
        LocalDateTime dueSlot = now.minusMinutes(10);

        // 1. Due DAILY_COLLECTION schedule -> stores FileStore XLSX, enqueues outbox per recipient, logs EMAIL, advances
        ReportSchedule dueDaily = saveSchedule(ReportCode.DAILY_COLLECTION, LoanType.BUSINESS, branch1.getId(),
            "ops@shreenidhi.in,audit@audit.org", ScheduleFrequency.DAILY, dueSlot);

        reportDispatchJob.dispatchDueSchedules();

        ReportSchedule afterFirstRun = scheduleRepository.findById(dueDaily.getId()).orElseThrow();
        assertThat(afterFirstRun.getLastRunAt()).isNotNull();
        assertThat(afterFirstRun.getNextRunAt()).isAfter(now);
        assertThat(afterFirstRun.getRetryCount()).isZero();

        List<NotificationOutbox> outboxRows = outboxRepository.findAll();
        assertThat(outboxRows).hasSize(2);
        OutboxMailPayload firstPayload = objectMapper.readValue(outboxRows.get(0).getPayloadJson(), OutboxMailPayload.class);
        assertThat(firstPayload.attachment()).isNotNull();
        assertThat(fileStore.exists(firstPayload.attachment().fileKey())).isTrue();

        Integer emailLogs = jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_core.report_download_log WHERE format = 'EMAIL' AND user_id = ?",
            Integer.class, SystemUser.ID);
        assertThat(emailLogs).isEqualTo(1);

        // Repeating the same slot when job_run_log already succeeded skips duplicate enqueue
        jdbc.update("UPDATE sn_core.report_schedule SET next_run_at = ? WHERE id = ?", dueSlot, dueDaily.getId());
        reportDispatchJob.dispatchDueSchedules();
        assertThat(outboxRepository.count()).isEqualTo(2);

        // 2. Empty OVERDUE_EMI schedule -> advances nextRunAt cleanly with NO mail & NO download log row
        ReportSchedule emptyOverdue = saveSchedule(ReportCode.OVERDUE_EMI, LoanType.BUSINESS, branch2.getId(),
            "ops@shreenidhi.in", ScheduleFrequency.DAILY, dueSlot.minusMinutes(5));
        reportDispatchJob.dispatchDueSchedules();
        ReportSchedule overdueAfter = scheduleRepository.findById(emptyOverdue.getId()).orElseThrow();
        assertThat(overdueAfter.getNextRunAt()).isAfter(now);
        assertThat(outboxRepository.count()).isEqualTo(2);
        assertThat(jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_core.report_download_log WHERE format = 'EMAIL'", Integer.class)).isEqualTo(1);

        // 3. Failing OVERDUE_EMI schedule -> retries 3 times, then 4th failure resets retryCount, advances nextRunAt, sends alert
        ReportSchedule failingSched = saveSchedule(ReportCode.OVERDUE_EMI, LoanType.GROUP, null,
            "ops@shreenidhi.in", ScheduleFrequency.DAILY, dueSlot.minusMinutes(1));
        doThrow(new RuntimeException("Simulated report DB failure"))
            .when(overdueEmiReportService).buildScheduledExport(any(), any(), any(), any(), any(), any());

        reportDispatchJob.dispatchDueSchedules(); // retry 1
        assertThat(scheduleRepository.findById(failingSched.getId()).orElseThrow().getRetryCount()).isEqualTo(1);
        reportDispatchJob.dispatchDueSchedules(); // retry 2
        assertThat(scheduleRepository.findById(failingSched.getId()).orElseThrow().getRetryCount()).isEqualTo(2);
        reportDispatchJob.dispatchDueSchedules(); // retry 3
        assertThat(scheduleRepository.findById(failingSched.getId()).orElseThrow().getRetryCount()).isEqualTo(3);
        reportDispatchJob.dispatchDueSchedules(); // exhausted -> reset + advance + alert

        ReportSchedule exhausted = scheduleRepository.findById(failingSched.getId()).orElseThrow();
        assertThat(exhausted.getRetryCount()).isZero();
        assertThat(exhausted.getNextRunAt()).isAfter(now);
        assertThat(outboxRepository.findAll())
            .anyMatch(o -> "alerts@shreenidhi.in".equals(o.getToAddress())
                && "report-schedule-failed".equals(o.getTemplateCode()));

        // 4. EXPORT_LIMIT_EXCEEDED alerts and advances immediately on first failure (no retries)
        ReportSchedule limitSched = saveSchedule(ReportCode.OVERDUE_EMI, LoanType.BUSINESS, branch1.getId(),
            "ops@shreenidhi.in", ScheduleFrequency.DAILY, dueSlot.minusMinutes(2));
        doThrow(new RuleViolationException("EXPORT_LIMIT_EXCEEDED", "Exceeds 5000 rows"))
            .when(overdueEmiReportService).buildScheduledExport(any(), any(), any(), any(), any(), any());
        long alertsBeforeLimit = outboxRepository.findAll().stream()
            .filter(o -> "report-schedule-failed".equals(o.getTemplateCode())).count();
        reportDispatchJob.dispatchDueSchedules();
        ReportSchedule afterLimit = scheduleRepository.findById(limitSched.getId()).orElseThrow();
        assertThat(afterLimit.getRetryCount()).isZero();
        assertThat(afterLimit.getNextRunAt()).isAfter(now);
        assertThat(outboxRepository.findAll().stream()
            .filter(o -> "report-schedule-failed".equals(o.getTemplateCode())).count())
            .isEqualTo(alertsBeforeLimit + 1);

        // 5. Run-now keeps nextRunAt unchanged
        Authentication manageAuth = auth(1L, LoanType.BUSINESS, Set.of(branch1.getId()), Map.of(
            ReportPermissions.SCHEDULE_VIEW, DataScope.ALL,
            ReportPermissions.SCHEDULE_MANAGE, DataScope.ALL
        ));
        LocalDateTime nextBeforeRunNow = scheduleRepository.findById(dueDaily.getId()).orElseThrow().getNextRunAt();
        mockMvc.perform(post("/api/reports/schedules/{id}/run-now", dueDaily.getId())
                .with(authentication(manageAuth)))
            .andExpect(status().isAccepted())
            .andExpect(jsonPath("$.recipients").value(2));
        assertThat(scheduleRepository.findById(dueDaily.getId()).orElseThrow().getNextRunAt())
            .isEqualTo(nextBeforeRunNow);
    }

    @Test // I10
    void outboxDispatchJobSendsWithAttachmentRetriesFailedMarksFailedAlertsAndDispatchesSms() throws Exception {
        LocalDateTime now = AppTime.now(clock);
        StoredFile stored = fileStore.put(
            FileCategory.REPORT_EXPORT,
            "loan-report.xlsx",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            new ByteArrayInputStream("xlsx-bytes".getBytes(StandardCharsets.UTF_8)),
            10);

        String payloadJson = objectMapper.writeValueAsString(new OutboxMailPayload(
            "Loan Report",
            Map.of("reportName", "Loan Report", "workspace", "Business", "branch", "All", "period", "24-12-2026", "rowCount", 1),
            new AttachmentRef(stored.key(), "loan-report.xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")));

        NotificationOutbox row1 = saveOutboxRow(Channel.EMAIL, "u1@shreenidhi.in", "report-scheduled", payloadJson, now.minusMinutes(1));
        NotificationOutbox row2 = saveOutboxRow(Channel.EMAIL, "u2@shreenidhi.in", "report-scheduled", payloadJson, now.minusMinutes(1));
        NotificationOutbox smsRow = saveOutboxRow(Channel.SMS, "9845000000", "due-reminder", "{}", now.minusMinutes(1));

        // Two concurrent dispatchers run simultaneously; each row sent exactly once, file deleted after last recipient
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch startGate = new CountDownLatch(1);
        Future<Integer> f1 = pool.submit(() -> {
            startGate.await();
            return outboxDispatchJob.run();
        });
        Future<Integer> f2 = pool.submit(() -> {
            startGate.await();
            return outboxDispatchJob.run();
        });
        startGate.countDown();
        int sentTotal = f1.get() + f2.get();
        pool.shutdown();

        // 2 emails + 1 SMS: since T-48 the job also dispatches SMS/WHATSAPP rows (log sender by default)
        assertThat(sentTotal).isEqualTo(3);
        verify(mailer, times(2)).send(any(MailMessage.class));
        assertThat(outboxRepository.findById(row1.getId()).orElseThrow().getStatus()).isEqualTo(OutboxStatus.SENT);
        assertThat(outboxRepository.findById(row2.getId()).orElseThrow().getStatus()).isEqualTo(OutboxStatus.SENT);
        assertThat(fileStore.exists(stored.key())).isFalse();
        assertThat(outboxRepository.findById(smsRow.getId()).orElseThrow().getStatus()).isEqualTo(OutboxStatus.SENT);

        // Failing mailer -> 3 retries +15 min each, then FAILED + alert row enqueued
        String failPayloadJson = objectMapper.writeValueAsString(new OutboxMailPayload(
            "Loan Report Fail",
            Map.of("reportName", "Loan Report", "workspace", "Business", "branch", "All", "period", "24-12-2026", "rowCount", 1),
            null));
        NotificationOutbox failRow = saveOutboxRow(Channel.EMAIL, "fail@shreenidhi.in", "report-scheduled", failPayloadJson, now.minusSeconds(5));
        doThrow(new RuntimeException("550 Mailbox unavailable for fail@shreenidhi.in")).when(mailer).send(any(MailMessage.class));

        for (int attempt = 1; attempt <= 3; attempt++) {
            outboxDispatchJob.run();
            NotificationOutbox mid = outboxRepository.findById(failRow.getId()).orElseThrow();
            assertThat(mid.getStatus()).isEqualTo(OutboxStatus.PENDING);
            assertThat(mid.getAttempts()).isEqualTo(attempt);
            assertThat(mid.getSendAfter()).isAfter(now.plusMinutes(14));
            assertThat(mid.getLastError()).contains("SMTP 550").doesNotContain("fail@shreenidhi.in");
            jdbc.update("UPDATE sn_core.notification_outbox SET send_after = ? WHERE id = ?", now.minusSeconds(1), failRow.getId());
        }

        // 4th attempt exhausts retries -> FAILED + alert enqueued
        outboxDispatchJob.run();
        NotificationOutbox finalFail = outboxRepository.findById(failRow.getId()).orElseThrow();
        assertThat(finalFail.getStatus()).isEqualTo(OutboxStatus.FAILED);
        assertThat(outboxRepository.findAll())
            .anyMatch(o -> "alerts@shreenidhi.in".equals(o.getToAddress())
                && "report-schedule-failed".equals(o.getTemplateCode()));

        // Malformed payload_json counts as an attempt (review fix): PENDING, attempts = 1, send_after +15 min.
        // payload_json is a JSON column, so MySQL refuses syntactically invalid text; "malformed" here means
        // well-formed JSON that does not map to OutboxMailPayload (model must be an object).
        NotificationOutbox badRow = saveOutboxRow(Channel.EMAIL, "bad@shreenidhi.in", "report-scheduled",
            "{\"model\":\"not an object\"}", now.minusSeconds(5));
        outboxDispatchJob.run();
        NotificationOutbox badAfter = outboxRepository.findById(badRow.getId()).orElseThrow();
        assertThat(badAfter.getStatus()).isEqualTo(OutboxStatus.PENDING);
        assertThat(badAfter.getAttempts()).isEqualTo(1);
        assertThat(badAfter.getSendAfter()).isAfter(now.plusMinutes(14));
        assertThat(badAfter.getLastError()).isNotBlank().doesNotContain("bad@shreenidhi.in");
    }

    private NotificationOutbox saveOutboxRow(
        Channel channel, String to, String template, String payloadJson, LocalDateTime sendAfter
    ) {
        JobActor.set(SystemUser.ID);
        NotificationOutbox n = new NotificationOutbox();
        n.setChannel(channel);
        n.setToAddress(to);
        n.setTemplateCode(template);
        n.setPayloadJson(payloadJson);
        n.setStatus(OutboxStatus.PENDING);
        n.setSendAfter(sendAfter);
        return outboxRepository.saveAndFlush(n);
    }

    private ReportSchedule saveSchedule(
        ReportCode code, LoanType loanType, Long branchId, String recipients, ScheduleFrequency freq, LocalDateTime nextRun
    ) {
        JobActor.set(SystemUser.ID);
        ReportSchedule s = new ReportSchedule();
        s.setReportCode(code);
        s.setLoanType(loanType);
        s.setBranchId(branchId);
        s.setRecipients(recipients);
        s.setFrequency(freq);
        s.setRunTime(LocalTime.of(8, 0));
        s.setFiltersJson("{\"period\":\"RUN_DATE\"}");
        s.setNextRunAt(nextRun);
        s.setActive(true);
        return scheduleRepository.saveAndFlush(s);
    }

    private Branch saveBranch(Long regionId, String code, String name) {
        Branch b = new Branch();
        b.setRegionId(regionId);
        b.setCode(code);
        b.setName(name);
        b.setLoanType(RoleLoanType.BOTH);
        b.setActive(true);
        return branchRepository.saveAndFlush(b);
    }

    private void cleanAll() {
        jdbc.update("DELETE FROM sn_core.report_download_log");
        jdbc.update("DELETE FROM sn_core.report_schedule");
        jdbc.update("DELETE FROM sn_core.notification_outbox");
        jdbc.update("DELETE FROM sn_core.job_run_log");
        jdbc.update("DELETE FROM sn_core.audit_log");
        jdbc.update("DELETE FROM sn_core.number_sequence");
        jdbc.update("DELETE FROM sn_core.branch");
        jdbc.update("DELETE FROM sn_core.region");
        jdbc.update("DELETE FROM sn_core.state");
    }

    private static Authentication auth(
        Long userId, LoanType loanType, Set<Long> branches, Map<String, DataScope> grants
    ) {
        return AccessAuthentications.from(
            new AccessClaims(userId, loanType, branches, grants), "t26sched", "T26 Sched");
    }
}

