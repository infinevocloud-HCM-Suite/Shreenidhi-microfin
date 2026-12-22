package com.shreenidhi.microfin.business.customers.api;

/** Request payload to soft-remove a customer KYC file. */
public record CustomerRemoveFileRequest(
    String reason
) {
}
