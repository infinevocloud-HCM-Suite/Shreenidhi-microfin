package com.shreenidhi.microfin.business.customers.api;

import java.time.LocalDate;

/** Active guarantee row shown on the customer profile Applications tab (T-34). */
public record CustomerGuaranteeRow(
    Long applicationId,
    String applicationNumber,
    String borrowerName,
    int seqNo,
    String status,
    String currentStage,
    LocalDate appliedOn
) {
}
