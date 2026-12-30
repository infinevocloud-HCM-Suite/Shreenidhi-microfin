package com.shreenidhi.microfin.group.applications.api;

import java.util.List;

/** Tele-verification state and attempt history for a group application. */
public record GroupTeleVerificationView(
    String phoneCalled,
    long failedAttempts,
    long maxTeleAttempts,
    long remainingAttempts,
    boolean verified,
    List<GroupTeleAttemptView> attempts
) {
}
