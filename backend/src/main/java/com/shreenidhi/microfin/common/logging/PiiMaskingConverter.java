package com.shreenidhi.microfin.common.logging;

import ch.qos.logback.classic.pattern.ClassicConverter;
import ch.qos.logback.classic.spi.ILoggingEvent;
import java.util.regex.Pattern;

/** Logback converter that redacts PII (Aadhaar, PAN, mobile numbers) and credentials from log messages. */
public class PiiMaskingConverter extends ClassicConverter {

    private static final Pattern AADHAAR_PATTERN = Pattern.compile("(?<!\\d)\\d{8}(\\d{4})(?!\\d|\\.\\d)");
    private static final Pattern PAN_PATTERN = Pattern.compile("(?<![A-Za-z0-9])[A-Z]{5}\\d([0-9]{3}[A-Z])(?![A-Za-z0-9])");
    private static final Pattern MOBILE_PATTERN = Pattern.compile("(?<!\\d)[6-9]\\d{5}(\\d{4})(?!\\d|\\.\\d)");
    private static final Pattern SECRET_KV_PATTERN = Pattern.compile("(?i)\\b(password|token)\\s*=\\s*[^\\s,;]+");
    private static final Pattern BEARER_PATTERN = Pattern.compile("(?i)\\bBearer\\s+[A-Za-z0-9\\-._~+/]+=*");

    @Override
    public String convert(ILoggingEvent event) {
        return mask(event == null ? null : event.getFormattedMessage());
    }

    /** Applies all PII and credential masking rules to a log or error message string. */
    public static String mask(String message) {
        if (message == null || message.isEmpty()) {
            return message;
        }
        String result = AADHAAR_PATTERN.matcher(message).replaceAll("••••••••$1");
        result = PAN_PATTERN.matcher(result).replaceAll("••••••$1");
        result = MOBILE_PATTERN.matcher(result).replaceAll("••••••$1");
        result = SECRET_KV_PATTERN.matcher(result).replaceAll("$1=***");
        result = BEARER_PATTERN.matcher(result).replaceAll("Bearer ***");
        return result;
    }
}

