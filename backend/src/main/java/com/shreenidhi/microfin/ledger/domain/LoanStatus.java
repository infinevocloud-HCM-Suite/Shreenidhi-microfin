package com.shreenidhi.microfin.ledger.domain;

/** Lifecycle status of an active or settled loan account. */
public enum LoanStatus {
    ACTIVE,
    OVERDUE,
    NPA,
    CLOSED,
    FORECLOSED,
    WRITTEN_OFF
}
