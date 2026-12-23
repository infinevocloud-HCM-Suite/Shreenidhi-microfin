package com.shreenidhi.microfin.business.customers.api;

import java.util.List;

/** Full customer profile response including active KYC files, business loans, applications, and guarantees. */
public record CustomerProfileResponse(
    CustomerResponse customer,
    List<CustomerFileResponse> files,
    List<CustomerLoanRow> loans,
    List<CustomerApplicationRow> applications,
    List<CustomerGuaranteeRow> guarantees
) {
}
