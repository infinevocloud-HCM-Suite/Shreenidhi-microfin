package com.shreenidhi.microfin.ledger.domain;

/** Kind of non-schedule charge or adjustment posted to a loan account. */
public enum ChargeType {
    PROCESSING_FEE,
    OTHER_FEE,
    PENALTY,
    WAIVER,
    REBATE,
    WRITE_OFF,
    BOUNCE
}
