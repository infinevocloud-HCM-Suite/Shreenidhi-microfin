package com.shreenidhi.microfin.business.customers.api;

import java.util.List;

/** Full customer profile response including active KYC files and business loans. */
public record CustomerProfileResponse(
    CustomerResponse customer,
    List<CustomerFileResponse> files,
    List<CustomerLoanRow> loans
) {
}
