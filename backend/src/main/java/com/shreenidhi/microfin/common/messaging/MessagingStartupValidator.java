package com.shreenidhi.microfin.common.messaging;

import jakarta.annotation.PostConstruct;
import java.util.List;
import org.springframework.stereotype.Component;

/** Fails fast at startup if a configured SMS or WhatsApp provider has no supporting {@link MessageSender}. */
@Component
public class MessagingStartupValidator {

    private final MessagingProperties properties;
    private final List<MessageSender> senders;

    public MessagingStartupValidator(MessagingProperties properties, List<MessageSender> senders) {
        this.properties = properties;
        this.senders = senders;
    }

    @PostConstruct
    void validate() {
        checkChannel(MessageChannelKind.SMS, properties.getSms().getProvider());
        checkChannel(MessageChannelKind.WHATSAPP, properties.getWhatsapp().getProvider());
    }

    private void checkChannel(MessageChannelKind channel, String provider) {
        boolean supported = senders.stream().anyMatch(s -> s.supports(channel));
        if (!supported) {
            throw new IllegalStateException(
                "No MessageSender registered for channel " + channel + " with provider '" + provider + "'");
        }
    }
}
