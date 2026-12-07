package com.shreenidhi.microfin.core.notify.domain;

/** Processing state of a {@link NotificationOutbox} row. */
public enum OutboxStatus {
    PENDING,
    SENT,
    FAILED
}
