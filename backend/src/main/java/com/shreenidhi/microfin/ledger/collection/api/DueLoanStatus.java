package com.shreenidhi.microfin.ledger.collection.api;

/** Derived collection status chip for a loan on the Collection Dues list (T-20 rule 7). */
public enum DueLoanStatus {
    DUE,
    OVERDUE,
    PARTIAL,
    PAID_TODAY,
    NOT_DUE,
    ADVANCE
}
