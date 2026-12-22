package com.shreenidhi.microfin.business.customers.api;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Application row shown on the customer profile Applications tab (T-34). */
public record CustomerApplicationRow(
    Long id,
    String applicationNumber,
    String productName,
    BigDecimal requestedAmount,
    String currentStage,
    String stageStatus,
    String status,
    LocalDate appliedOn
) {
}
