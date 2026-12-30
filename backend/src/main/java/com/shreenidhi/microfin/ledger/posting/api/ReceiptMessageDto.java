package com.shreenidhi.microfin.ledger.posting.api;

import com.shreenidhi.microfin.core.notify.domain.Channel;
import com.shreenidhi.microfin.core.notify.domain.OutboxStatus;
import java.time.LocalDateTime;

/** Outbound receipt SMS/WhatsApp delivery status returned by the API (recipient always masked). */
public record ReceiptMessageDto(
    Long id,
    Channel channel,
    String maskedRecipient,
    String templateCode,
    String language,
    OutboxStatus status,
    int attempts,
    String lastError,
    LocalDateTime sendAfter,
    LocalDateTime sentAt,
    LocalDateTime createdAt
) {
}
