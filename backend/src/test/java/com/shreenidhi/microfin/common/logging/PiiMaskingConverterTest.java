package com.shreenidhi.microfin.common.logging;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.LoggingEvent;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

class PiiMaskingConverterTest {

    @Test
    void masksAadhaarPanMobileAndSecretsWhileKeepingAmountsAndLongerNumbers() {
        String input = "aadhaar=123456789012 pan=ABCDE1234F mobile=9876543210 "
            + "password=secret token=tok123 authorization=Bearer eyJhbGciOiJIUzI1NiJ9 "
            + "amount=100000000000.00 ref=12345678901234";

        String masked = PiiMaskingConverter.mask(input);

        assertThat(masked)
            .contains("aadhaar=••••••••9012")
            .contains("pan=••••••234F")
            .contains("mobile=••••••3210")
            .contains("password=***")
            .contains("token=***")
            .contains("Bearer ***")
            .contains("amount=100000000000.00")
            .contains("ref=12345678901234")
            .doesNotContain("123456789012 ")
            .doesNotContain("ABCDE1234F")
            .doesNotContain("9876543210")
            .doesNotContain("secret")
            .doesNotContain("tok123")
            .doesNotContain("eyJhbGciOiJIUzI1NiJ9");
    }

    @Test
    void convertsLogbackEventFormattedMessage() {
        PiiMaskingConverter converter = new PiiMaskingConverter();
        Logger logger = (Logger) LoggerFactory.getLogger("test.logger");
        LoggingEvent event = new LoggingEvent("fqcn", logger, Level.INFO, "customer aadhaar {}", null,
            new Object[]{"123456789012"});

        assertThat(converter.convert(event)).isEqualTo("customer aadhaar ••••••••9012");
    }

    @Test
    void masksExceptionMessagesInTheStackTracePart() {
        Logger logger = (Logger) LoggerFactory.getLogger("test.logger");
        PiiMaskingThrowableConverter converter = new PiiMaskingThrowableConverter();
        converter.setContext(logger.getLoggerContext());
        converter.start();
        LoggingEvent event = new LoggingEvent("fqcn", logger, Level.ERROR, "insert failed",
            new IllegalStateException("Duplicate entry '9876543210' for key uk_phone, aadhaar 123456789012"), null);

        String out = converter.convert(event);

        assertThat(out)
            .contains("IllegalStateException")
            .contains("••••••3210")
            .contains("••••••••9012")
            .doesNotContain("9876543210")
            .doesNotContain("123456789012");
    }
}

