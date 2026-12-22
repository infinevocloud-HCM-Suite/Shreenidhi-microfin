package com.shreenidhi.microfin.ledger.domain;

/** Lifecycle status of a receipt reversal request. */
public enum ReversalStatus {
    PENDING,
    APPROVED,
    REJECTED,
    CANCELLED
}
