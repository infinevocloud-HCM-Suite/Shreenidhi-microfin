package com.shreenidhi.microfin.common.messaging;

import java.util.Map;

/** Immutable outbound SMS or WhatsApp message handed to a {@link MessageSender}. */
public record OutboundMessage(
    MessageChannelKind channel,
    String toPhone,
    String templateCode,
    String language,
    String body,
    Map<String, String> variables
) {

    public OutboundMessage {
        variables = variables == null ? Map.of() : Map.copyOf(variables);
    }
}
