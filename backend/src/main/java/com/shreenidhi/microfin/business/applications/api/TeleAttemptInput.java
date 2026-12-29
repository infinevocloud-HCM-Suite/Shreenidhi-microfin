package com.shreenidhi.microfin.business.applications.api;

import com.shreenidhi.microfin.business.applications.domain.TeleCallResult;
import com.shreenidhi.microfin.business.applications.domain.TelePerson;
import java.time.LocalDate;

/** One call attempt entry in {@link TeleVerificationRequest}. Phone and caller come from the server. */
public record TeleAttemptInput(
    TelePerson person,
    TeleCallResult result,
    LocalDate nextCallOn,
    String remarks
) {
}
