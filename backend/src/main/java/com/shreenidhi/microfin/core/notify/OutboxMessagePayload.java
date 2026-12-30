package com.shreenidhi.microfin.core.notify;

/** JSON payload stored in {@code sn_core.notification_outbox.payload_json} for SMS/WhatsApp receipt dispatch (T-48). */
public record OutboxMessagePayload(
    String receiptKey,
    String loanType,
    Long receiptId,
    String receiptNumber,
    String loanNumber,
    String receiptDate,
    String amount,
    String modeLabel,
    String outstandingAfter,
    String branchName,
    String companyName,
    String language,
    boolean settlement,
    String body
) {
}
