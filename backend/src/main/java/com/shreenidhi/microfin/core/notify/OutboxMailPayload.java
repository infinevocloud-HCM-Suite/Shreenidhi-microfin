package com.shreenidhi.microfin.core.notify;

import java.util.Map;

/** JSON payload stored in {@code sn_core.notification_outbox.payload_json} for email dispatch (T-26 rule 15). */
public record OutboxMailPayload(
    String subject,
    Map<String, Object> model,
    AttachmentRef attachment
) {

    public OutboxMailPayload {
        model = model == null ? Map.of() : Map.copyOf(model);
    }

    /** Reference to an optional attachment stored in {@code FileStore}. */
    public record AttachmentRef(
        String fileKey,
        String fileName,
        String contentType
    ) {
    }
}

