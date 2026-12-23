package com.shreenidhi.microfin.business.applications.domain;

/** Action requested on the tele-verification endpoint (spec §2 rule 10). */
public enum TeleAction {
    LOG_ATTEMPT,
    COMPLETE,
    REJECT,
    SEND_BACK
}
