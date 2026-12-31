package com.shreenidhi.microfin.group.applications.domain;

/** Action submitted at the group {@code TELE_VERIFICATION} stage. */
public enum GroupTeleAction {
    LOG_ATTEMPT,
    COMPLETE,
    SEND_BACK,
    REJECT
}
