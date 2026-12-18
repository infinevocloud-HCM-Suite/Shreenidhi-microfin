package com.shreenidhi.microfin.business.agents.domain;

/** Reason an agent-to-loan assignment row ended. */
public enum AssignmentEndReason {
    MOVED,
    REMOVED,
    REVERTED,
    COVER_ENDED,
    LOAN_CLOSED,
    MIGRATED
}
