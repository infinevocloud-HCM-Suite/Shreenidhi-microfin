package com.shreenidhi.microfin.ledger.domain;

/** Settlement status of a loan charge row. */
public enum ChargeStatus {
    OPEN,
    PARTLY_PAID,
    PAID,
    WAIVED,
    REVERSED
}
