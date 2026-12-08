package com.shreenidhi.microfin.ledger.domain;

/** Payment state of a single scheduled installment row. */
public enum InstallmentStatus {
    PENDING,
    PARTLY_PAID,
    PAID,
    OVERDUE
}
