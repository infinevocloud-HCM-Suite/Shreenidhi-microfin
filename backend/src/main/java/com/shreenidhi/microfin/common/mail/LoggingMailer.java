package com.shreenidhi.microfin.common.mail;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.AnyNestedCondition;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** Development/test mailer that logs template metadata without exposing recipient addresses or body. */
@Component
@Conditional(LoggingMailer.Condition.class)
@EnableConfigurationProperties(MailProperties.class)
public class LoggingMailer implements Mailer {

    private static final Logger log = LoggerFactory.getLogger(LoggingMailer.class);

    @Override
    public void send(MailMessage msg) {
        log.info("Mail logged template={} subject='{}' recipients={}",
            msg.templateCode(),
            msg.subject(),
            msg.to().size());
    }

    static final class Condition extends AnyNestedCondition {

        Condition() {
            super(ConfigurationPhase.REGISTER_BEAN);
        }

        @Profile({"dev", "test"})
        static final class DevOrTestProfile {
        }

        @ConditionalOnProperty(name = "app.mail.provider", havingValue = "log", matchIfMissing = true)
        static final class LogProvider {
        }
    }
}

