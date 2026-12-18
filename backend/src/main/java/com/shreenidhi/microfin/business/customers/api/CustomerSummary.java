package com.shreenidhi.microfin.business.customers.api;

import com.shreenidhi.microfin.business.customers.domain.CustomerStatus;

/** Compact customer summary returned by lookup and {@code CustomerReadService}. */
public record CustomerSummary(
    Long id,
    String customerNumber,
    String name,
    String phone,
    String aadhaarNumber,
    Long branchId,
    String branchName,
    CustomerStatus status,
    long activeLoans,
    long totalLoans
) {
}
