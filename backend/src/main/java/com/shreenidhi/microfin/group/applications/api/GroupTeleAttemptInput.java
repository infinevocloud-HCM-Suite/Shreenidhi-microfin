package com.shreenidhi.microfin.group.applications.api;

import com.shreenidhi.microfin.group.applications.domain.GroupTeleResult;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;

/** Single tele-verification call attempt payload. */
public record GroupTeleAttemptInput(
    @NotNull GroupTeleResult result,
    LocalDate nextCallOn,
    @Size(max = 500) String remarks
) {
}
