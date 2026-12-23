package com.shreenidhi.microfin.business.applications.api;

/** Guarantor view returned inside {@link BusinessApplicationDetail}. */
public record GuarantorView(
    Long id,
    int seqNo,
    Long customerId,
    String name,
    String phone,
    String aadhaarNumber,
    String panNumber,
    String relation,
    String relationLabel,
    String relationOther,
    String occupation,
    String address
) {
}
