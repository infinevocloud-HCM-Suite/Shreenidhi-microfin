package com.shreenidhi.microfin.ledger.domain;

/** Component category to which a receipt allocation line applies. */
public enum AllocationKind {
    PENALTY,
    INTEREST,
    PRINCIPAL,
    FEE,
    ADVANCE
}
