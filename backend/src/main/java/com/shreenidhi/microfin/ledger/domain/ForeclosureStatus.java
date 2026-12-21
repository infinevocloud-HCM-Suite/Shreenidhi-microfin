package com.shreenidhi.microfin.ledger.domain;

/** Lifecycle status of a loan foreclosure request (T-12 §5). */
public enum ForeclosureStatus {
    REQUESTED,
    APPROVED,
    SETTLED,
    REJECTED
}
