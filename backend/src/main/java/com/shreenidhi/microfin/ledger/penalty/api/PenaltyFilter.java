package com.shreenidhi.microfin.ledger.penalty.api;

/** Filter and derived status values for a loan's penalty list. */
public enum PenaltyFilter {
    ALL,
    UNPAID,
    PARTLY_PAID,
    PAID,
    WAIVED
}
