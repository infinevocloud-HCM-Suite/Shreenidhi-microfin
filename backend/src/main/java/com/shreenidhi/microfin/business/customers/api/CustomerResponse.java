package com.shreenidhi.microfin.business.customers.api;

import com.shreenidhi.microfin.business.customers.domain.CustomerStatus;
import com.shreenidhi.microfin.business.customers.domain.Gender;
import com.shreenidhi.microfin.business.customers.domain.MaritalStatus;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** Detailed business customer response with Aadhaar and PAN masked unless permitted. */
public record CustomerResponse(
    Long id,
    String customerNumber,
    String name,
    Gender gender,
    MaritalStatus maritalStatus,
    LocalDate dateOfBirth,
    String phone,
    String email,
    String address,
    String district,
    Long stateId,
    String stateName,
    String pincode,
    String aadhaarNumber,
    String panNumber,
    String businessName,
    String businessType,
    String businessTypeLabel,
    Long branchId,
    String branchName,
    CustomerStatus status,
    String statusReason,
    boolean needsReview,
    Long version,
    LocalDateTime createdAt
) {
}
