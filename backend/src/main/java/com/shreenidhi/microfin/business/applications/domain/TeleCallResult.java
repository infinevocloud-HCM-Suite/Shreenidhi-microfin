package com.shreenidhi.microfin.business.applications.domain;

/** Result of a tele-verification call ({@code sn_business.tele_verification.result}). */
public enum TeleCallResult {
    VERIFIED,
    NOT_VERIFIED,
    UNREACHABLE,
    REFUSED,
    CALL_BACK
}
