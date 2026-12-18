package com.shreenidhi.microfin.business.customers.api;

import com.shreenidhi.microfin.business.customers.domain.CustomerStatus;

/** Row in the paged business customer list. */
public record CustomerListRow(
    Long id,
    String customerNumber,
    String name,
    String phone,
    String aadhaarNumber,
    String branchName,
    CustomerStatus status,
    boolean needsReview,
    long activeLoans
) {
}
