package com.shreenidhi.microfin.common.mail;

import java.util.Arrays;

/** Attachment payload for {@link MailMessage}. */
public record MailAttachment(String fileName, String contentType, byte[] content) {

    public MailAttachment {
        content = content == null ? new byte[0] : Arrays.copyOf(content, content.length);
    }

    @Override
    public byte[] content() {
        return Arrays.copyOf(content, content.length);
    }
}

