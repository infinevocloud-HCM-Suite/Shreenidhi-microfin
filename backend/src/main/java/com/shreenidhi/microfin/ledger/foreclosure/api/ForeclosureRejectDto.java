package com.shreenidhi.microfin.ledger.foreclosure.api;

/** Checker rejection payload (T-12 rule 16; note length 10–500 enforced in service as DECISION_NOTE_REQUIRED). */
public record ForeclosureRejectDto(
    String note
) {
}
