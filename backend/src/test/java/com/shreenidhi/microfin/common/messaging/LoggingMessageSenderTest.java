package com.shreenidhi.microfin.common.messaging;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

/** Unit tests for {@link LoggingMessageSender} (T-48 U3). */
class LoggingMessageSenderTest {

    @Test
    void logsMaskedPhoneAndNeverRawPhone() {
        MessagingProperties props = new MessagingProperties();
        LoggingMessageSender sender = new LoggingMessageSender(props);

        Logger logger = (Logger) LoggerFactory.getLogger(LoggingMessageSender.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            assertThat(sender.supports(MessageChannelKind.SMS)).isTrue();
            assertThat(sender.supports(MessageChannelKind.WHATSAPP)).isTrue();

            sender.send(new OutboundMessage(
                MessageChannelKind.SMS,
                "+919876543210",
                "receipt-posted",
                "en",
                "Test receipt message",
                Map.of()));

            assertThat(appender.list).hasSize(1);
            String formatted = appender.list.get(0).getFormattedMessage();
            assertThat(formatted)
                .contains("******3210")
                .contains("channel=SMS")
                .contains("template=receipt-posted")
                .doesNotContain("9876543210")
                .doesNotContain("+9198765");
        } finally {
            logger.detachAppender(appender);
        }
    }
}
