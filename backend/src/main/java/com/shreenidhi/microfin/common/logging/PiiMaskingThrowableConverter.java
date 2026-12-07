package com.shreenidhi.microfin.common.logging;

import ch.qos.logback.classic.pattern.ThrowableProxyConverter;
import ch.qos.logback.classic.spi.ILoggingEvent;

/**
 * Logback converter for the exception part of a log line: exception messages (for example a JDBC
 * "Duplicate entry '9876543210'") get the same PII masking as the message itself (rule 12).
 */
public class PiiMaskingThrowableConverter extends ThrowableProxyConverter {

    @Override
    public String convert(ILoggingEvent event) {
        return PiiMaskingConverter.mask(super.convert(event));
    }
}
