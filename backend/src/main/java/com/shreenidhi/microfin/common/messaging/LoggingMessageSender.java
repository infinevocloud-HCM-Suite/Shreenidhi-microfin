package com.shreenidhi.microfin.common.messaging;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

/** Default development/test sender that logs masked delivery metadata without exposing raw phone numbers. */
@Component
@EnableConfigurationProperties(MessagingProperties.class)
public class LoggingMessageSender implements MessageSender {

    private static final Logger log = LoggerFactory.getLogger(LoggingMessageSender.class);
    static final String PROVIDER_LOG = "log";

    private final MessagingProperties properties;

    public LoggingMessageSender(MessagingProperties properties) {
        this.properties = properties;
    }

    @Override
    public boolean supports(MessageChannelKind channel) {
        if (channel == null) {
            return false;
        }
        String provider = switch (channel) {
            case SMS -> properties.getSms().getProvider();
            case WHATSAPP -> properties.getWhatsapp().getProvider();
        };
        return PROVIDER_LOG.equalsIgnoreCase(provider == null ? "" : provider.trim());
    }

    @Override
    public void send(OutboundMessage message) {
        int chars = message.body() == null ? 0 : message.body().length();
        log.info("[MSG-LOG] channel={} to={} template={} chars={}",
            message.channel(),
            PhoneMasker.mask(message.toPhone()),
            message.templateCode(),
            chars);
    }
}
