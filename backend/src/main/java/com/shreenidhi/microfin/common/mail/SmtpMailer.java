package com.shreenidhi.microfin.common.mail;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.Properties;
import org.springframework.boot.autoconfigure.condition.AllNestedConditions;
import org.springframework.boot.autoconfigure.condition.ConditionOutcome;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.SpringBootCondition;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.core.env.Profiles;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

/** SMTP {@link Mailer} using STARTTLS and 10 s timeouts when {@code app.mail.provider=smtp} outside dev/test. */
@Component
@Conditional(SmtpMailer.Condition.class)
@EnableConfigurationProperties({ MailProperties.class, SmtpMailProperties.class })
public class SmtpMailer implements Mailer {

    private static final String TIMEOUT_MS = "10000";

    private final MailProperties mailProperties;
    private final SmtpMailProperties smtpProperties;
    private final MailTemplates mailTemplates;

    public SmtpMailer(
        MailProperties mailProperties,
        SmtpMailProperties smtpProperties,
        MailTemplates mailTemplates
    ) {
        this.mailProperties = Objects.requireNonNull(mailProperties, "mailProperties must not be null");
        this.smtpProperties = Objects.requireNonNull(smtpProperties, "smtpProperties must not be null");
        this.mailTemplates = Objects.requireNonNull(mailTemplates, "mailTemplates must not be null");
    }

    @Override
    public void send(MailMessage msg) {
        Objects.requireNonNull(msg, "msg must not be null");
        if (msg.to().isEmpty()) {
            throw new IllegalArgumentException("Mail message must have at least one recipient");
        }
        String host = smtpProperties.getHost();
        if (host == null || host.isBlank()) {
            throw new IllegalStateException("MAIL_HOST must be configured for SMTP mailer");
        }

        String html = mailTemplates.render(msg.templateCode(), msg.model());
        JavaMailSenderImpl sender = buildSender(host.trim());
        try {
            MimeMessage mime = sender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(mime, true, StandardCharsets.UTF_8.name());
            helper.setFrom(mailProperties.getFromAddress(), mailProperties.getFromName());
            helper.setTo(msg.to().toArray(String[]::new));
            helper.setSubject(msg.subject() == null ? "" : msg.subject());
            helper.setText(html, true);
            for (MailAttachment att : msg.attachments()) {
                String contentType = att.contentType() == null || att.contentType().isBlank()
                    ? "application/octet-stream"
                    : att.contentType();
                helper.addAttachment(att.fileName(), new ByteArrayResource(att.content()), contentType);
            }
            sender.send(mime);
        } catch (MessagingException | UnsupportedEncodingException | MailException ex) {
            throw new IllegalStateException("SMTP delivery failed: " + ex.getClass().getSimpleName(), ex);
        }
    }

    private JavaMailSenderImpl buildSender(String host) {
        JavaMailSenderImpl sender = new JavaMailSenderImpl();
        sender.setHost(host);
        sender.setPort(smtpProperties.getPort());
        if (smtpProperties.getUsername() != null && !smtpProperties.getUsername().isBlank()) {
            sender.setUsername(smtpProperties.getUsername().trim());
        }
        if (smtpProperties.getPassword() != null && !smtpProperties.getPassword().isEmpty()) {
            sender.setPassword(smtpProperties.getPassword());
        }
        Properties props = sender.getJavaMailProperties();
        props.put("mail.transport.protocol", "smtp");
        props.put("mail.smtp.auth", Boolean.toString(
            smtpProperties.getUsername() != null && !smtpProperties.getUsername().isBlank()));
        props.put("mail.smtp.starttls.enable", "true");
        props.put("mail.smtp.starttls.required", "true");
        props.put("mail.smtp.connectiontimeout", TIMEOUT_MS);
        props.put("mail.smtp.timeout", TIMEOUT_MS);
        props.put("mail.smtp.writetimeout", TIMEOUT_MS);
        return sender;
    }

    static final class Condition extends AllNestedConditions {

        Condition() {
            super(ConfigurationPhase.REGISTER_BEAN);
        }

        @ConditionalOnProperty(name = "app.mail.provider", havingValue = "smtp")
        static final class SmtpProvider {
        }

        @org.springframework.context.annotation.Conditional(NotDevOrTestProfile.class)
        static final class NonDevProfile {
        }
    }

    static final class NotDevOrTestProfile extends SpringBootCondition {
        @Override
        public ConditionOutcome getMatchOutcome(ConditionContext context, AnnotatedTypeMetadata metadata) {
            boolean devOrTest = context.getEnvironment().acceptsProfiles(Profiles.of("dev", "test"));
            return devOrTest
                ? ConditionOutcome.noMatch("dev/test profile uses LoggingMailer")
                : ConditionOutcome.match("non-dev/test profile");
        }
    }
}

