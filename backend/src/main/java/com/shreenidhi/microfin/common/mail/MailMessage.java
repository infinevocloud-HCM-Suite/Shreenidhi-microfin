package com.shreenidhi.microfin.common.mail;

import java.util.List;
import java.util.Map;

/** Email message specification rendered from a template code and model. */
public record MailMessage(
    List<String> to,
    String subject,
    String templateCode,
    Map<String, Object> model,
    List<MailAttachment> attachments
) {

    public MailMessage {
        to = to == null ? List.of() : List.copyOf(to);
        model = model == null ? Map.of() : Map.copyOf(model);
        attachments = attachments == null ? List.of() : List.copyOf(attachments);
    }
}

