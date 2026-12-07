package com.shreenidhi.microfin.ledger.domain;

/** Posting state of a loan receipt. */
public enum ReceiptStatus {
    POSTED,
    PENDING_CLEARANCE,
    REVERSED
}
