package com.shreenidhi.microfin.common.messaging;

/** Provider-agnostic port for sending outbound SMS or WhatsApp messages. */
public interface MessageSender {

    boolean supports(MessageChannelKind channel);

    void send(OutboundMessage message);
}
