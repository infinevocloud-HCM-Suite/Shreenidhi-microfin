package com.shreenidhi.microfin.core.notify;

import com.shreenidhi.microfin.common.files.FileStore;
import com.shreenidhi.microfin.common.mail.MailAttachment;
import com.shreenidhi.microfin.common.mail.MailMessage;
import com.shreenidhi.microfin.common.mail.Mailer;
import com.shreenidhi.microfin.common.messaging.MessageChannelKind;
import com.shreenidhi.microfin.common.messaging.MessageSender;
import com.shreenidhi.microfin.common.messaging.OutboundMessage;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.notify.OutboxMailPayload.AttachmentRef;
import com.shreenidhi.microfin.core.notify.domain.Channel;
import com.shreenidhi.microfin.core.notify.domain.NotificationOutbox;
import com.shreenidhi.microfin.core.notify.domain.NotificationOutboxRepository;
import com.shreenidhi.microfin.core.notify.domain.OutboxStatus;
import com.shreenidhi.microfin.core.settings.AppSettings;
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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Claims and dispatches one due {@code EMAIL} outbox row inside its own short transaction (T-26 rule 15). */
@Slf4j
@Service
@RequiredArgsConstructor
public class OutboxRowProcessor {

    public static final String SETTING_SMS_MAX_RETRIES = "notify.sms.max_retries";
    public static final String SETTING_SMS_RETRY_DELAY = "notify.sms.retry_delay_minutes";
    private static final Pattern SMTP_CODE_PATTERN = Pattern.compile("\\b([45]\\d{2})\\b");
    private static final int RETRY_DELAY_MINUTES = 15;
    private static final int MAX_ERROR_LEN = 1000;

    private final NotificationOutboxRepository outboxRepository;
    private final FileStore fileStore;
    private final Mailer mailer;
    private final List<MessageSender> messageSenders;
    private final AppSettings appSettings;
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

    /** Claims and processes one due {@code SMS} or {@code WHATSAPP} outbox row (T-48 §8.3). */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean processNextDueMessage() {
        LocalDateTime now = AppTime.now(clock);
        Optional<NotificationOutbox> maybe = outboxRepository.claimNextDueMessage(now);
        if (maybe.isEmpty()) {
            return false;
        }
        NotificationOutbox row = maybe.get();
        try {
            // Read only what dispatch needs: SMS/WhatsApp rows may come from features other than T-48
            // receipts (different payload shapes). Malformed JSON still throws and counts as an attempt.
            JsonNode payload = objectMapper.readTree(stringVal(row.getPayloadJson(), "{}"));
            MessageChannelKind kind = toChannelKind(row.getChannel());
            MessageSender sender = messageSenders.stream()
                .filter(s -> s.supports(kind))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("No MessageSender for " + row.getChannel()));
            sender.send(new OutboundMessage(
                kind,
                row.getToAddress(),
                row.getTemplateCode(),
                textOrNull(payload, "language"),
                textOrNull(payload, "body"),
                Map.of(
                    "receiptNumber", stringVal(textOrNull(payload, "receiptNumber"), ""),
                    "loanNumber", stringVal(textOrNull(payload, "loanNumber"), ""))));
            row.setStatus(OutboxStatus.SENT);
            row.setSentAt(now);
            row.setLastError(null);
            outboxRepository.saveAndFlush(row);
        } catch (RuntimeException ex) {
            int nextAttempts = row.getAttempts() + 1;
            row.setAttempts(nextAttempts);
            String safeErr = formatSafeMessageError(ex);
            row.setLastError(safeErr);
            long maxRetries = Math.max(0L, Math.min(appSettings.getLong(SETTING_SMS_MAX_RETRIES), 20L));
            long delayMinutes = Math.max(1L, Math.min(appSettings.getLong(SETTING_SMS_RETRY_DELAY), 1440L));
            if (nextAttempts <= maxRetries) {
                row.setSendAfter(now.plusMinutes(delayMinutes));
                outboxRepository.saveAndFlush(row);
                log.warn("Message delivery attempt {} failed for outbox id={} channel={} error={}; retry at {}",
                    nextAttempts, row.getId(), row.getChannel(), safeErr, row.getSendAfter());
            } else {
                row.setStatus(OutboxStatus.FAILED);
                outboxRepository.saveAndFlush(row);
                log.warn("Message delivery failed permanently for outbox id={} channel={} error={}",
                    row.getId(), row.getChannel(), safeErr);
            }
        }
        return true;
    }

    private static MessageChannelKind toChannelKind(Channel channel) {
        return switch (channel) {
            case SMS -> MessageChannelKind.SMS;
            case WHATSAPP -> MessageChannelKind.WHATSAPP;
            default -> throw new IllegalStateException("Unsupported messaging channel: " + channel);
        };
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
        return formatSafeError(ex, "SMTP");
    }

    public static String formatSafeMessageError(Throwable ex) {
        return formatSafeError(ex, "HTTP");
    }

    private static String formatSafeError(Throwable ex, String codeLabel) {
        if (ex == null) {
            return "UnknownError";
        }
        Throwable root = ex;
        String statusCode = null;
        while (root != null) {
            String msg = root.getMessage();
            if (msg != null && statusCode == null) {
                Matcher m = SMTP_CODE_PATTERN.matcher(msg);
                if (m.find()) {
                    statusCode = m.group(1);
                }
            }
            if (root.getCause() == null || root.getCause() == root) {
                break;
            }
            root = root.getCause();
        }
        String className = root.getClass().getSimpleName();
        String summary = statusCode != null ? className + " " + codeLabel + " " + statusCode : className;
        return summary.length() > MAX_ERROR_LEN ? summary.substring(0, MAX_ERROR_LEN) : summary;
    }

    private static String textOrNull(JsonNode node, String field) {
        JsonNode v = node == null ? null : node.get(field);
        return v == null || v.isNull() ? null : v.asText();
    }

    private static String stringVal(Object val, String fallback) {
        return val == null ? fallback : String.valueOf(val);
    }
}

