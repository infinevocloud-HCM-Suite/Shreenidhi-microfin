package com.shreenidhi.microfin.business.customers.api;

/** Response for {@code GET /api/business/customers/lookup}. */
public record CustomerLookupResponse(
    boolean found,
    Boolean inScope,
    CustomerSummary customer,
    String customerNumber,
    String branchName
) {

    public static CustomerLookupResponse notFound() {
        return new CustomerLookupResponse(false, null, null, null, null);
    }

    public static CustomerLookupResponse inScope(CustomerSummary customer) {
        return new CustomerLookupResponse(true, true, customer, null, null);
    }

    public static CustomerLookupResponse outOfScope(String customerNumber, String branchName) {
        return new CustomerLookupResponse(true, false, null, customerNumber, branchName);
    }
}
