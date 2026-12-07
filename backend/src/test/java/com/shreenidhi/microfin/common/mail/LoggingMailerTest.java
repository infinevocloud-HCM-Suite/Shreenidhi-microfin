package com.shreenidhi.microfin.common.mail;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

class LoggingMailerTest {

    @Test
    void logsTemplateCodeAndRecipientCountWithoutAddresses() {
        Logger logger = (Logger) LoggerFactory.getLogger(LoggingMailer.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);

        try {
            LoggingMailer mailer = new LoggingMailer();
            mailer.send(new MailMessage(
                List.of("alice@example.com", "bob@example.com"),
                "Daily Summary",
                "test-mail",
                Map.of("amount", "100.00"),
                List.of()
            ));

            assertThat(appender.list).hasSize(1);
            String line = appender.list.getFirst().getFormattedMessage();
            assertThat(line)
                .contains("test-mail")
                .contains("Daily Summary")
                .contains("recipients=2")
                .doesNotContain("alice@example.com")
                .doesNotContain("bob@example.com");
        } finally {
            logger.detachAppender(appender);
        }
    }
}

