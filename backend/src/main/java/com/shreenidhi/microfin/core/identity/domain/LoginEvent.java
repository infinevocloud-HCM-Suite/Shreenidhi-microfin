package com.shreenidhi.microfin.core.identity.domain;

/** Event type recorded in {@code sn_core.login_audit}. */
public enum LoginEvent {
    LOGIN_OK,
    LOGIN_FAIL,
    LOGOUT,
    LOCKED,
    PASSWORD_RESET,
    SESSION_ENDED,
    TOKEN_REUSE
}
