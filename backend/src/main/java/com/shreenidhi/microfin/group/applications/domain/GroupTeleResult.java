package com.shreenidhi.microfin.group.applications.domain;

/** Outcome of a group tele-verification call ({@code sn_group.tele_verification.result}). */
public enum GroupTeleResult {
    VERIFIED,
    NOT_VERIFIED,
    UNREACHABLE,
    REFUSED,
    CALL_BACK;

    public boolean isFailed() {
        return this != VERIFIED;
    }

    public boolean requiresNextCallOn() {
        return this == UNREACHABLE || this == CALL_BACK;
    }
}
