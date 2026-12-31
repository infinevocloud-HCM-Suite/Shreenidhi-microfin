package com.shreenidhi.microfin.core.notify;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.shreenidhi.microfin.common.files.FileStore;
import com.shreenidhi.microfin.common.mail.Mailer;
import com.shreenidhi.microfin.common.messaging.LoggingMessageSender;
import com.shreenidhi.microfin.common.messaging.MessageChannelKind;
import com.shreenidhi.microfin.common.messaging.MessageSender;
import com.shreenidhi.microfin.common.messaging.MessagingProperties;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.notify.domain.Channel;
import com.shreenidhi.microfin.core.notify.domain.NotificationOutbox;
import com.shreenidhi.microfin.core.notify.domain.NotificationOutboxRepository;
import com.shreenidhi.microfin.core.notify.domain.OutboxStatus;
import com.shreenidhi.microfin.core.settings.AppSettings;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

/** Unit tests for {@link OutboxRowProcessor#processNextDueMessage()} (T-48 U4). */
class OutboxRowProcessorMessageTest {

    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-02-20T05:00:00Z"), AppTime.IST);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    void marksSentOnSuccess() {
        NotificationOutboxRepository repo = mock(NotificationOutboxRepository.class);
        MessageSender sender = mock(MessageSender.class);
        AppSettings settings = mock(AppSettings.class);
        NotificationOutbox row = sampleRow(0);
        when(repo.claimNextDueMessage(any())).thenReturn(Optional.of(row));
        when(sender.supports(MessageChannelKind.SMS)).thenReturn(true);

        OutboxRowProcessor processor = new OutboxRowProcessor(
            repo, mock(FileStore.class), mock(Mailer.class), List.of(sender),
            settings, mock(ReportAlertService.class), MAPPER, FIXED_CLOCK);

        assertThat(processor.processNextDueMessage()).isTrue();
        assertThat(row.getStatus()).isEqualTo(OutboxStatus.SENT);
        assertThat(row.getSentAt()).isEqualTo(AppTime.now(FIXED_CLOCK));
        assertThat(row.getLastError()).isNull();
    }

    @Test
    void sendsRowWithEmptyPayloadThroughLogSender() {
        // Rows from other features (e.g. a due-reminder with payload {}) must still go out via the log sender.
        NotificationOutboxRepository repo = mock(NotificationOutboxRepository.class);
        AppSettings settings = mock(AppSettings.class);
        NotificationOutbox row = sampleRow(0);
        row.setToAddress("9845000000");
        row.setTemplateCode("due-reminder");
        row.setPayloadJson("{}");
        when(repo.claimNextDueMessage(any())).thenReturn(Optional.of(row));

        OutboxRowProcessor processor = new OutboxRowProcessor(
            repo, mock(FileStore.class), mock(Mailer.class),
            List.of(new LoggingMessageSender(new MessagingProperties())),
            settings, mock(ReportAlertService.class), MAPPER, FIXED_CLOCK);

        assertThat(processor.processNextDueMessage()).isTrue();
        assertThat(row.getLastError()).isNull();
        assertThat(row.getStatus()).isEqualTo(OutboxStatus.SENT);
    }

    @Test
    void retriesThenMarksFailedWithSanitisedError() {
        NotificationOutboxRepository repo = mock(NotificationOutboxRepository.class);
        MessageSender sender = mock(MessageSender.class);
        AppSettings settings = mock(AppSettings.class);
        when(settings.getLong(OutboxRowProcessor.SETTING_SMS_MAX_RETRIES)).thenReturn(2L);
        when(settings.getLong(OutboxRowProcessor.SETTING_SMS_RETRY_DELAY)).thenReturn(15L);
        when(sender.supports(MessageChannelKind.SMS)).thenReturn(true);
        doThrow(new IllegalStateException("gateway HTTP 503 for 9876543210"))
            .when(sender).send(any());

        OutboxRowProcessor processor = new OutboxRowProcessor(
            repo, mock(FileStore.class), mock(Mailer.class), List.of(sender),
            settings, mock(ReportAlertService.class), MAPPER, FIXED_CLOCK);

        NotificationOutbox retryRow = sampleRow(0);
        when(repo.claimNextDueMessage(any())).thenReturn(Optional.of(retryRow));
        assertThat(processor.processNextDueMessage()).isTrue();
        assertThat(retryRow.getStatus()).isEqualTo(OutboxStatus.PENDING);
        assertThat(retryRow.getAttempts()).isEqualTo(1);
        assertThat(retryRow.getSendAfter()).isEqualTo(AppTime.now(FIXED_CLOCK).plusMinutes(15));
        assertThat(retryRow.getLastError())
            .contains("IllegalStateException")
            .contains("HTTP 503")
            .doesNotContain("SMTP")
            .doesNotContain("9876543210");

        NotificationOutbox exhaustedRow = sampleRow(2);
        when(repo.claimNextDueMessage(any())).thenReturn(Optional.of(exhaustedRow));
        assertThat(processor.processNextDueMessage()).isTrue();
        assertThat(exhaustedRow.getStatus()).isEqualTo(OutboxStatus.FAILED);
        assertThat(exhaustedRow.getAttempts()).isEqualTo(3);
        assertThat(exhaustedRow.getLastError())
            .contains("IllegalStateException")
            .contains("HTTP 503")
            .doesNotContain("SMTP")
            .doesNotContain("9876543210");
    }

    private static NotificationOutbox sampleRow(int attempts) {
        NotificationOutbox row = new NotificationOutbox();
        row.setId(42L);
        row.setChannel(Channel.SMS);
        row.setToAddress("+919876543210");
        row.setTemplateCode("receipt-posted");
        row.setPayloadJson(MAPPER.writeValueAsString(new OutboxMessagePayload(
            "BUSINESS:1", "BUSINESS", 1L, "B001/25-26/00001", "LN-1",
            "20-02-2026", "500.00", "Cash", "1,000.00", "Main", "Shreenidhi Finance",
            "en", false, "Receipt body")));
        row.setStatus(OutboxStatus.PENDING);
        row.setAttempts(attempts);
        row.setSendAfter(LocalDateTime.of(2026, 2, 20, 10, 0));
        return row;
    }
}
