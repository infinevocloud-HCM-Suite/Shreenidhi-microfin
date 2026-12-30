package com.shreenidhi.microfin.group.applications.api;

import com.shreenidhi.microfin.group.applications.domain.GroupTelePerson;
import com.shreenidhi.microfin.group.applications.domain.GroupTeleResult;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** One logged group tele-verification attempt. */
public record GroupTeleAttemptView(
    Long id,
    GroupTelePerson person,
    String phoneCalled,
    int attemptNo,
    LocalDate callDate,
    LocalDateTime calledAt,
    Long calledBy,
    String calledByName,
    GroupTeleResult result,
    LocalDate nextCallOn,
    String remarks
) {
}
