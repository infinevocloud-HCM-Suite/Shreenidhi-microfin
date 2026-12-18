package com.shreenidhi.microfin.core.audit.domain;

/** Canonical audit action values recorded in {@code sn_core.audit_log}. */
public enum AuditAction {
    INSERT,
    UPDATE,
    DELETE,
    POST,
    REVERSE,
    STAGE,
    STATUS,
    LOGIN,
    LOGOUT,
    FILE_VIEW,
    SETTING,
    PERMISSION,
    FORECLOSE
}
