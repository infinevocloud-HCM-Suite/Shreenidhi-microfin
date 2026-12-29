package com.shreenidhi.microfin.core.notify;

import com.shreenidhi.microfin.common.files.FileStore;
import com.shreenidhi.microfin.common.mail.MailAttachment;
import com.shreenidhi.microfin.common.mail.MailMessage;
import com.shreenidhi.microfin.common.mail.Mailer;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.notify.OutboxMailPayload.AttachmentRef;
import com.shreenidhi.microfin.core.notify.domain.NotificationOutbox;
import com.shreenidhi.microfin.core.notify.domain.NotificationOutboxRepository;
import com.shreenidhi.microfin.core.notify.domain.OutboxStatus;
import java.io.IOException;
import java.io.InputStream;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/** Claims and dispatches one due {@code EMAIL} outbox row inside its own short transaction (T-26 rule 15). */
@Slf4j
@Service
@RequiredArgsConstructor
public class OutboxRowProcessor {

    private static final Pattern SMTP_CODE_PATTERN = Pattern.compile("\\b([45]\\d{2})\\b");
    private static final int RETRY_DELAY_MINUTES = 15;
    private static final int MAX_ERROR_LEN = 1000;

    private final NotificationOutboxRepository outboxRepository;
    private final FileStore fileStore;
    private final Mailer mailer;
    private final ReportAlertService alertService;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    /** Claims and processes one due email outbox row; returns a result indicating whether a row ran and any completed fileKey to clean up. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public ProcessResult processNextDueEmail() {
        LocalDateTime now = AppTime.now(clock);
        Optional<NotificationOutbox> maybe = outboxRepository.claimNextDueEmail(now);
        if (maybe.isEmpty()) {
            return ProcessResult.NONE;
        }
        NotificationOutbox row = maybe.get();
        OutboxMailPayload payload = null;
        String fileKey = null;
        String completedFileKey = null;

        try {
            // Parsed inside the try so a malformed payload counts as an attempt and ends in FAILED (rule 15).
            payload = parsePayload(row.getPayloadJson());
            fileKey = payload.attachment() != null ? payload.attachment().fileKey() : null;
            List<MailAttachment> attachments = loadAttachment(payload.attachment());
            mailer.send(new MailMessage(
                List.of(row.getToAddress()),
                payload.subject(),
                row.getTemplateCode(),
                payload.model(),
                attachments));
            row.setStatus(OutboxStatus.SENT);
            row.setSentAt(now);
            row.setLastError(null);
            outboxRepository.saveAndFlush(row);
            completedFileKey = fileKey;
        } catch (RuntimeException ex) {
            int nextAttempts = row.getAttempts() + 1;
            row.setAttempts(nextAttempts);
            String safeErr = formatSafeError(ex);
            row.setLastError(safeErr);
            int maxRetries = alertService.maxRetries();
            if (nextAttempts <= maxRetries) {
                row.setSendAfter(now.plusMinutes(RETRY_DELAY_MINUTES));
                outboxRepository.saveAndFlush(row);
            } else {
                row.setStatus(OutboxStatus.FAILED);
                outboxRepository.saveAndFlush(row);
                completedFileKey = fileKey;
                if (!ReportAlertService.TEMPLATE_FAILED.equals(row.getTemplateCode())) {
                    Map<String, Object> model = payload != null ? payload.model() : Map.of();
                    alertService.enqueueScheduleFailureAlert(
                        stringVal(model.get("reportName"), row.getTemplateCode()),
                        stringVal(model.get("workspace"), "-"),
                        stringVal(model.get("branch"), "-"),
                        stringVal(model.get("period"), "-"),
                        safeErr);
                } else {
                    log.warn("Alert mail delivery failed for outbox id={} error={}", row.getId(), safeErr);
                }
            }
        }
        return new ProcessResult(true, completedFileKey);
    }

    /** Deletes an attachment in a fresh snapshot after the email row's SENT/FAILED commit is visible. */
    @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
    public void cleanupUnusedAttachment(String fileKey) {
        if (fileKey == null || fileKey.isBlank()) {
            return;
        }
        synchronized (fileKey.intern()) {
            if (outboxRepository.countPendingByFileKey(fileKey) == 0 && fileStore.exists(fileKey)) {
                try {
                    fileStore.delete(fileKey);
                } catch (RuntimeException ex) {
                    if (fileStore.exists(fileKey)) {
                        throw ex;
                    }
                }
            }
        }
    }

    public record ProcessResult(boolean processed, String completedFileKey) {
        static final ProcessResult NONE = new ProcessResult(false, null);
    }

    private OutboxMailPayload parsePayload(String json) {
        if (json == null || json.isBlank()) {
            return new OutboxMailPayload("", Map.of(), null);
        }
        return objectMapper.readValue(json, OutboxMailPayload.class);
    }

    private List<MailAttachment> loadAttachment(AttachmentRef ref) {
        if (ref == null || ref.fileKey() == null || ref.fileKey().isBlank()) {
            return List.of();
        }
        try (InputStream in = fileStore.get(ref.fileKey())) {
            byte[] bytes = in.readAllBytes();
            return List.of(new MailAttachment(ref.fileName(), ref.contentType(), bytes));
        } catch (IOException ex) {
            throw new IllegalStateException("Attachment read failed", ex);
        }
    }

    public static String formatSafeError(Throwable ex) {
        if (ex == null) {
            return "UnknownError";
        }
        Throwable root = ex;
        String smtpCode = null;
        while (root != null) {
            String msg = root.getMessage();
            if (msg != null && smtpCode == null) {
                Matcher m = SMTP_CODE_PATTERN.matcher(msg);
                if (m.find()) {
                    smtpCode = m.group(1);
                }
            }
            if (root.getCause() == null || root.getCause() == root) {
                break;
            }
            root = root.getCause();
        }
        String className = root.getClass().getSimpleName();
        String summary = smtpCode != null ? className + " SMTP " + smtpCode : className;
        return summary.length() > MAX_ERROR_LEN ? summary.substring(0, MAX_ERROR_LEN) : summary;
    }

    private static String stringVal(Object val, String fallback) {
        return val == null ? fallback : String.valueOf(val);
    }
}

