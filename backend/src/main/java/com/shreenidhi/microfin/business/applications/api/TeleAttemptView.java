package com.shreenidhi.microfin.business.applications.api;

import com.shreenidhi.microfin.business.applications.domain.TeleCallResult;
import com.shreenidhi.microfin.business.applications.domain.TelePerson;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** One historical tele-verification call attempt. */
public record TeleAttemptView(
    Long id,
    TelePerson person,
    Long guarantorId,
    String phoneCalled,
    int attemptNo,
    LocalDate callDate,
    LocalDateTime calledAt,
    Long calledBy,
    String calledByName,
    TeleCallResult result,
    LocalDate nextCallOn,
    String remarks
) {
}
