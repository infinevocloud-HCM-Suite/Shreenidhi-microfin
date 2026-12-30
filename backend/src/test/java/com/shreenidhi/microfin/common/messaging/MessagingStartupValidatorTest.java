package com.shreenidhi.microfin.common.messaging;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link MessagingStartupValidator} (T-48 rule 12). */
class MessagingStartupValidatorTest {

    @Test
    void passesWhenConfiguredProvidersAreSupported() {
        MessagingProperties props = new MessagingProperties();
        LoggingMessageSender sender = new LoggingMessageSender(props);
        MessagingStartupValidator validator = new MessagingStartupValidator(props, List.of(sender));

        assertThatCode(validator::validate).doesNotThrowAnyException();
    }

    @Test
    void failsFastWhenProviderIsUnknown() {
        MessagingProperties props = new MessagingProperties();
        props.getSms().setProvider("unknown-gateway");
        LoggingMessageSender sender = new LoggingMessageSender(props);
        MessagingStartupValidator validator = new MessagingStartupValidator(props, List.of(sender));

        assertThatThrownBy(validator::validate)
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("SMS")
            .hasMessageContaining("unknown-gateway");
    }
}

