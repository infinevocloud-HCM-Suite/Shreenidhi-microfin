package com.shreenidhi.microfin.ledger.posting.api;

import com.shreenidhi.microfin.core.notify.domain.Channel;
import jakarta.validation.constraints.NotNull;

/** Request payload to manually enqueue an SMS or WhatsApp receipt confirmation (T-48 §7). */
public record SendReceiptMessageRequest(
    @NotNull Channel channel,
    String language
) {
}
