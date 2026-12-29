package com.shreenidhi.microfin.business.applications.api;

import com.shreenidhi.microfin.business.applications.domain.TelePerson;

/** Current tele-verification status and attempt counts for one active subject. */
public record TeleSubjectView(
    TelePerson person,
    Long guarantorId,
    String name,
    String currentPhone,
    String status,
    int failedCount,
    int attemptsLeft
) {
}
