package com.shreenidhi.microfin.ledger.domain;

/** Accounting journal entry classification. */
public enum JournalEntryType {
    RECEIPT,
    DISBURSEMENT,
    CHARGE,
    WAIVER,
    REBATE,
    REVERSAL,
    WRITE_OFF,
    HANDOVER
}
