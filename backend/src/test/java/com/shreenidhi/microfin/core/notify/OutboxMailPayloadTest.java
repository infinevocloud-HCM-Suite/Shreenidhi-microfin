package com.shreenidhi.microfin.core.notify;

import static org.assertj.core.api.Assertions.assertThat;

import com.shreenidhi.microfin.core.notify.OutboxMailPayload.AttachmentRef;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

/** Unit tests for outbox payload serialization and PII-free error formatting (T-26 U6). */
class OutboxMailPayloadTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void jsonRoundTripPreservesSubjectModelAndAttachment() {
        OutboxMailPayload payload = new OutboxMailPayload(
            "Overdue EMI Report — Business",
            Map.of("reportName", "Overdue EMI Report", "rowCount", 12),
            new AttachmentRef("report-export/2026/overdue.xlsx", "overdue.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"));

        String json = objectMapper.writeValueAsString(payload);
        OutboxMailPayload restored = objectMapper.readValue(json, OutboxMailPayload.class);

        assertThat(restored.subject()).isEqualTo(payload.subject());
        assertThat(restored.model()).containsEntry("reportName", "Overdue EMI Report");
        assertThat(restored.attachment()).isEqualTo(payload.attachment());
    }

    @Test
    void formatSafeErrorExcludesRecipientAddressesAndBodiesAndKeepsClassAndSmtpCode() {
        RuntimeException ex = new RuntimeException(
            "550 Requested action not taken: mailbox unavailable for secret.recipient@example.com with body text");
        String safe = OutboxRowProcessor.formatSafeError(ex);

        assertThat(safe).contains("RuntimeException");
        assertThat(safe).contains("SMTP 550");
        assertThat(safe).doesNotContain("secret.recipient@example.com");
        assertThat(safe).doesNotContain("body text");
    }
}

