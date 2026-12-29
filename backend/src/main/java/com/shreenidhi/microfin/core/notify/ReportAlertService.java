package com.shreenidhi.microfin.core.notify;

import com.shreenidhi.microfin.core.identity.StaffReadService;
import com.shreenidhi.microfin.core.notify.domain.Channel;
import com.shreenidhi.microfin.core.settings.AppSettings;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Resolves alert recipients and enqueues {@code report-schedule-failed} outbox notifications (T-26 rule 16). */
@Service
@RequiredArgsConstructor
public class ReportAlertService {

    public static final String TEMPLATE_FAILED = "report-schedule-failed";
    public static final String SETTING_ALERT_RECIPIENTS = "report.email_alert_recipients";
    public static final String SETTING_MAX_RETRIES = "report.email_max_retries";

    private final AppSettings appSettings;
    private final StaffReadService staffReadService;
    private final OutboxService outboxService;

    @Transactional(propagation = Propagation.MANDATORY)
    public void enqueueScheduleFailureAlert(
        String reportName,
        String workspace,
        String branchLabel,
        String slotLabel,
        String reasonCode
    ) {
        List<String> recipients = resolveAlertRecipients();
        if (recipients.isEmpty()) {
            return;
        }
        Map<String, Object> model = new LinkedHashMap<>();
        model.put("reportName", safeText(reportName));
        model.put("workspace", safeText(workspace));
        model.put("branch", safeText(branchLabel));
        model.put("slot", safeText(slotLabel));
        model.put("reasonCode", safeText(reasonCode));

        OutboxMailPayload payload = new OutboxMailPayload(
            "Report delivery failed: " + safeText(reportName) + " (" + safeText(workspace) + ")",
            model,
            null);

        for (String email : recipients) {
            outboxService.enqueue(Channel.EMAIL, email, TEMPLATE_FAILED, payload);
        }
    }

    public int maxRetries() {
        long val = appSettings.getLong(SETTING_MAX_RETRIES);
        return val < 0 ? 0 : (int) Math.min(val, 20L);
    }

    public List<String> resolveAlertRecipients() {
        String configured = appSettings.getText(SETTING_ALERT_RECIPIENTS);
        Set<String> addresses = new LinkedHashSet<>();
        if (configured != null && !configured.isBlank()) {
            Arrays.stream(configured.split(","))
                .map(s -> s.trim().toLowerCase(Locale.ROOT))
                .filter(s -> !s.isEmpty() && s.contains("@"))
                .forEach(addresses::add);
        }
        if (addresses.isEmpty()) {
            staffReadService.activeAdminEmails().stream()
                .map(s -> s.trim().toLowerCase(Locale.ROOT))
                .filter(s -> !s.isEmpty())
                .forEach(addresses::add);
        }
        return List.copyOf(addresses);
    }

    private static String safeText(String val) {
        return val == null || val.isBlank() ? "-" : val.trim();
    }
}

